package com.openage.android.engine.assets

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream

/**
 * Manages runtime storage, Google Drive / HTTPS streaming download with resume support,
 * Zip-Slip-safe extraction, SHA-256 verification, and inspection of official AoE2:DE assets on Android.
 */
class AssetRepository(private val context: Context) {

    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val cookieJar = object : CookieJar {
        private val store = ConcurrentHashMap<String, List<Cookie>>()
        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            store[url.host] = cookies
        }

        override fun loadForRequest(url: HttpUrl): List<Cookie> =
            store[url.host].orEmpty()
    }

    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .cookieJar(cookieJar)
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val _state = MutableStateFlow<AssetInstallState>(AssetInstallState.Checking)
    val state: StateFlow<AssetInstallState> = _state.asStateFlow()

    @Volatile
    private var activeCall: okhttp3.Call? = null

    @Volatile
    private var cancelRequested: Boolean = false

    val assetsRootDir: File
        get() {
            val base = context.getExternalFilesDir("openage_assets")
                ?: File(context.filesDir, "openage_assets")
            if (!base.exists()) base.mkdirs()
            return base
        }

    private val manifestFile: File
        get() = File(assetsRootDir, "manifest.json")

    fun cancelActiveDownload() {
        cancelRequested = true
        activeCall?.cancel()
        activeCall = null
        val partialBytes = File(assetsRootDir, "openage_aoe2_classico.zip.tmp").takeIf { it.isFile }?.length() ?: 0L
        val detail = if (partialBytes > 0L) {
            val mb = String.format(java.util.Locale.US, "%.1f MB", partialBytes / (1024.0 * 1024.0))
            "Download pausado ($mb salvos). Toque em Baixar para retomar de onde parou."
        } else {
            "Download cancelado. Toque em Baixar para instalar o pacote oficial."
        }
        _state.value = AssetInstallState.NotInstalled(
            storagePath = assetsRootDir.absolutePath,
            detail = detail
        )
    }

    suspend fun scanInstalledAssets(): AssetInstallState = withContext(Dispatchers.IO) {
        if (_state.value is AssetInstallState.Downloading ||
            _state.value is AssetInstallState.Extracting ||
            _state.value is AssetInstallState.Verifying
        ) {
            return@withContext _state.value
        }

        _state.value = AssetInstallState.Checking
        val root = assetsRootDir
        val existingFiles = root.walkTopDown()
            .filter { it.isFile && it.name != "manifest.json" && !it.name.endsWith(".tmp") }
            .toList()

        if (existingFiles.isEmpty()) {
            val partialBytes = File(root, "openage_aoe2_classico.zip.tmp").takeIf { it.isFile }?.length() ?: 0L
            val detail = if (partialBytes > 0L) {
                val mb = String.format(java.util.Locale.US, "%.1f MB", partialBytes / (1024.0 * 1024.0))
                "Download parcial encontrado ($mb). Toque para continuar em segundo plano."
            } else {
                "Pacote oficial ainda não instalado. Baixe o openage_aoe2_classico.zip para iniciar o jogo."
            }
            val notInstalled = AssetInstallState.NotInstalled(storagePath = root.absolutePath, detail = detail)
            _state.value = notInstalled
            return@withContext notInstalled
        }

        val manifest = loadOrBuildManifest(root, existingFiles)
        val ready = buildReadyState(root, manifest, existingFiles)
        if (ready.spriteCount == 0 || ready.terrainCount == 0 || ready.uiTextureCount == 0) {
            val incomplete = AssetInstallState.NotInstalled(
                storagePath = root.absolutePath,
                detail = "Assets incompletos detectados (SLD: ${ready.spriteCount}, Terrenos: ${ready.terrainCount}, UI: ${ready.uiTextureCount}). Baixe o pacote oficial completo."
            )
            _state.value = incomplete
            return@withContext incomplete
        }
        _state.value = ready
        ready
    }

    suspend fun installFromSource(source: AssetDownloadSource): Result<AssetInstallState> =
        withContext(Dispatchers.IO) {
            try {
                val root = assetsRootDir
                val result = source.fetchInto(root) { progressState ->
                    _state.value = progressState
                }
                val manifest = result.getOrElse { err ->
                    val failed = AssetInstallState.Error(
                        message = err.message ?: "Falha ao baixar o pacote de assets.",
                        storagePath = root.absolutePath
                    )
                    _state.value = failed
                    return@withContext Result.failure(err)
                }
                saveManifest(manifest)
                val finalState = scanInstalledAssets()
                Result.success(finalState)
            } catch (e: Exception) {
                val failed = AssetInstallState.Error(
                    message = e.message ?: "Erro inesperado ao instalar assets.",
                    storagePath = assetsRootDir.absolutePath
                )
                _state.value = failed
                Result.failure(e)
            }
        }

    /**
     * Downloads the classic AoE2:DE ZIP pack from Google Drive (or any direct HTTPS mirror),
     * handling Google Drive virus-scan interstitial pages, HTTP Range resume, SHA-256 verification,
     * and Zip-Slip-safe extraction with real progress reporting.
     */
    suspend fun downloadAndExtractZip(
        url: String = ClassicPackDefaults.SHARE_URL,
        expectedSha256: String? = ClassicPackDefaults.EXPECTED_SHA256,
        edition: SteamEdition = SteamEdition.AOE2_DE,
        sourceLabel: String = ClassicPackDefaults.PACK_LABEL
    ): Result<AssetInstallState> = withContext(Dispatchers.IO) {
        val root = assetsRootDir
        val tempZip = File(root, "openage_aoe2_classico.zip.tmp")
        cancelRequested = false
        try {
            val driveFileId = GoogleDriveUrlResolver.extractDriveFileId(url)
            var currentUrl = GoogleDriveUrlResolver.toDirectDownloadUrl(url)

            _state.value = AssetInstallState.Downloading(
                progress = 0f,
                bytesDownloaded = if (tempZip.exists()) tempZip.length() else 0L,
                totalBytes = -1L,
                currentFile = "Conectando ao Google Drive..."
            )

            // Resolve Google Drive interstitial HTML if returned, then stream binary archive
            var resolvedBinary = false
            var attempts = 0
            while (!resolvedBinary && attempts < 3 && !cancelRequested) {
                attempts++
                val existingLen = if (tempZip.exists()) tempZip.length() else 0L
                val reqBuilder = Request.Builder()
                    .url(currentUrl)
                    .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) OpenageAndroid/1.0")
                if (existingLen > 0L) {
                    reqBuilder.header("Range", "bytes=$existingLen-")
                }

                val call = httpClient.newCall(reqBuilder.build())
                activeCall = call
                call.execute().use { response ->
                    if (response.code == 416 && existingLen > 0L) {
                        // Already downloaded fully; proceed directly to SHA-256 verification
                        resolvedBinary = true
                        return@use
                    }
                    if (!response.isSuccessful) {
                        error("HTTP ${response.code}: não foi possível baixar o pacote de assets.")
                    }

                    val contentType = response.header("Content-Type").orEmpty().lowercase()
                    val body = response.body ?: error("Resposta vazia ao baixar o pacote.")

                    if (contentType.contains("text/html")) {
                        val html = body.string()
                        val confirmed = GoogleDriveUrlResolver.extractConfirmedUrlFromHtml(html, driveFileId)
                            ?: error("O Google Drive retornou uma página HTML sem link direto. Verifique se o arquivo está público.")
                        currentUrl = confirmed
                        return@use
                    }

                    val appendMode = response.code == 206 && existingLen > 0L
                    val remainingBytes = body.contentLength()
                    val totalBytes = if (remainingBytes > 0L) {
                        if (appendMode) existingLen + remainingBytes else remainingBytes
                    } else {
                        -1L
                    }

                    body.byteStream().use { input ->
                        FileOutputStream(tempZip, appendMode).use { output ->
                            val buffer = ByteArray(128 * 1024)
                            var downloaded = if (appendMode) existingLen else 0L
                            var lastEmit = 0L

                            while (!cancelRequested) {
                                val read = input.read(buffer)
                                if (read < 0) break
                                output.write(buffer, 0, read)
                                downloaded += read

                                val now = System.currentTimeMillis()
                                if (now - lastEmit >= 160L) {
                                    lastEmit = now
                                    val progress = if (totalBytes > 0L) {
                                        (downloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
                                    } else {
                                        -1f
                                    }
                                    _state.value = AssetInstallState.Downloading(
                                        progress = progress,
                                        bytesDownloaded = downloaded,
                                        totalBytes = totalBytes,
                                        currentFile = "openage_aoe2_classico.zip"
                                    )
                                }
                            }
                        }
                    }
                    if (cancelRequested) {
                        return@withContext Result.failure(IllegalStateException("Download pausado pelo usuário."))
                    }
                    resolvedBinary = true
                }
                activeCall = null
            }

            if (cancelRequested) {
                return@withContext Result.failure(IllegalStateException("Download pausado pelo usuário."))
            }

            if (!resolvedBinary || !tempZip.isFile || tempZip.length() < 64L) {
                error("Download incompleto ou arquivo ZIP inválido.")
            }

            // Full-file SHA-256 verification (works reliably even after HTTP Range resume!)
            if (!expectedSha256.isNullOrBlank()) {
                _state.value = AssetInstallState.Verifying("Verificando SHA-256 de openage_aoe2_classico.zip...")
                val actualHex = computeFileSha256(tempZip)
                if (!actualHex.equals(expectedSha256.trim(), ignoreCase = true)) {
                    tempZip.delete()
                    error("SHA-256 não confere. Esperado: ${expectedSha256.take(12)}…, obtido: ${actualHex.take(12)}…")
                }
            }

            extractZipSafely(tempZip, root)
            tempZip.delete()

            val extractedFiles = root.walkTopDown()
                .filter { it.isFile && it.name != "manifest.json" && !it.name.endsWith(".tmp") }
                .toList()
            val manifest = buildManifestFromFiles(root, extractedFiles, edition, sourceLabel)
            saveManifest(manifest)
            val ready = buildReadyState(root, manifest, extractedFiles)
            if (ready.spriteCount == 0 || ready.terrainCount == 0 || ready.uiTextureCount == 0) {
                error("O ZIP foi extraído, mas faltam arquivos oficiais (SLD: ${ready.spriteCount}, Terrenos: ${ready.terrainCount}, UI: ${ready.uiTextureCount}).")
            }
            _state.value = ready
            Result.success(ready)
        } catch (e: Exception) {
            activeCall = null
            if (cancelRequested) {
                return@withContext Result.failure(e)
            }
            val failed = AssetInstallState.Error(
                message = e.message ?: "Falha ao instalar o pacote ZIP.",
                storagePath = root.absolutePath
            )
            _state.value = failed
            Result.failure(e)
        }
    }

    suspend fun clearInstalledAssets() = withContext(Dispatchers.IO) {
        assetsRootDir.listFiles()?.forEach { it.deleteRecursively() }
        _state.value = AssetInstallState.NotInstalled(storagePath = assetsRootDir.absolutePath)
    }

    fun computeFileSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        BufferedInputStream(FileInputStream(file), 128 * 1024).use { input ->
            val buf = ByteArray(128 * 1024)
            while (true) {
                val read = input.read(buf)
                if (read < 0) break
                digest.update(buf, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun extractZipSafely(zipFile: File, targetDir: File) {
        val canonicalTarget = targetDir.canonicalPath + File.separator
        val topLevelPrefix = detectSingleWrapperPrefix(zipFile)

        runCatching {
            ZipFile(zipFile).use { zf ->
                val totalEntries = zf.size().coerceAtLeast(1)
                var processed = 0
                val entries = zf.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    processed++
                    val normalizedName = normalizeEntryPath(entry.name, topLevelPrefix)
                    if (normalizedName.isEmpty()) continue

                    val outFile = File(targetDir, normalizedName)
                    val canonicalOut = outFile.canonicalPath
                    if (!canonicalOut.startsWith(canonicalTarget)) {
                        throw SecurityException("Blocked unsafe ZIP entry path: ${entry.name}")
                    }
                    if (entry.isDirectory) {
                        outFile.mkdirs()
                    } else {
                        outFile.parentFile?.mkdirs()
                        zf.getInputStream(entry).use { ins ->
                            FileOutputStream(outFile).use { fos ->
                                ins.copyTo(fos, bufferSize = 64 * 1024)
                            }
                        }
                        if (processed % 25 == 0 || processed == totalEntries) {
                            _state.value = AssetInstallState.Extracting(
                                progress = (processed.toFloat() / totalEntries.toFloat()).coerceIn(0f, 1f),
                                currentEntry = normalizedName
                            )
                        }
                    }
                }
            }
        }.onFailure { err ->
            if (err is SecurityException) throw err
            // Fallback streaming extractor for non-seekable or unusual ZIPs
            extractZipStreamingFallback(zipFile, targetDir, canonicalTarget, topLevelPrefix)
        }
    }

    private fun extractZipStreamingFallback(
        zipFile: File,
        targetDir: File,
        canonicalTarget: String,
        topLevelPrefix: String
    ) {
        var extractedCount = 0
        ZipInputStream(BufferedInputStream(FileInputStream(zipFile))).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                val normalizedName = normalizeEntryPath(entry.name, topLevelPrefix)
                if (normalizedName.isNotEmpty()) {
                    val outFile = File(targetDir, normalizedName)
                    val canonicalOut = outFile.canonicalPath
                    if (!canonicalOut.startsWith(canonicalTarget)) {
                        throw SecurityException("Blocked unsafe ZIP entry path: ${entry.name}")
                    }
                    if (entry.isDirectory) {
                        outFile.mkdirs()
                    } else {
                        outFile.parentFile?.mkdirs()
                        FileOutputStream(outFile).use { fos ->
                            zis.copyTo(fos, bufferSize = 64 * 1024)
                        }
                        extractedCount++
                        if (extractedCount % 25 == 0) {
                            _state.value = AssetInstallState.Extracting(
                                progress = -1f,
                                currentEntry = normalizedName
                            )
                        }
                    }
                }
                zis.closeEntry()
            }
        }
    }

    private fun detectSingleWrapperPrefix(zipFile: File): String {
        val knownRoots = setOf("resources", "widgetui", "wwise")
        return runCatching {
            ZipFile(zipFile).use { zf ->
                var commonRoot: String? = null
                val entries = zf.entries()
                var checked = 0
                while (entries.hasMoreElements() && checked < 100) {
                    val name = entries.nextElement().name.replace('\\', '/').trimStart('/')
                    if (name.isEmpty()) continue
                    checked++
                    val firstSeg = name.substringBefore('/')
                    if (firstSeg.lowercase() in knownRoots) return ""
                    if (commonRoot == null) {
                        commonRoot = firstSeg
                    } else if (commonRoot != firstSeg) {
                        return ""
                    }
                }
                if (commonRoot != null) "$commonRoot/" else ""
            }
        }.getOrDefault("")
    }

    private fun normalizeEntryPath(rawName: String, stripPrefix: String): String {
        var clean = rawName.replace('\\', '/').trimStart('/')
        if (stripPrefix.isNotEmpty() && clean.startsWith(stripPrefix)) {
            clean = clean.removePrefix(stripPrefix)
        }
        return clean
    }

    private fun loadOrBuildManifest(root: File, files: List<File>): SteamAssetManifest {
        if (manifestFile.exists()) {
            runCatching {
                return json.decodeFromString<SteamAssetManifest>(manifestFile.readText())
            }
        }
        return buildManifestFromFiles(root, files, SteamEdition.AOE2_DE, ClassicPackDefaults.PACK_LABEL)
    }

    private fun buildManifestFromFiles(
        root: File,
        files: List<File>,
        edition: SteamEdition,
        sourceLabel: String
    ): SteamAssetManifest {
        val entries = files.take(500).map { f ->
            AssetFileEntry(
                relativePath = f.relativeTo(root).path,
                sizeBytes = f.length(),
                category = classifyExtension(f.extension.lowercase())
            )
        }
        return SteamAssetManifest(
            edition = edition,
            sourceLabel = sourceLabel,
            installedAtEpochMs = System.currentTimeMillis(),
            totalFiles = files.size,
            totalBytes = files.sumOf { it.length() },
            files = entries
        )
    }

    private fun saveManifest(manifest: SteamAssetManifest) {
        manifestFile.writeText(json.encodeToString(manifest))
    }

    private fun buildReadyState(
        root: File,
        manifest: SteamAssetManifest,
        files: List<File>
    ): AssetInstallState.Ready {
        var sprites = 0
        var terrains = 0
        var audio = 0
        var archives = 0
        var campaigns = 0
        var uiTextures = 0
        var videos = 0
        var locFiles = 0

        for (f in files) {
            val ext = f.extension.lowercase()
            val pathLower = f.relativeTo(root).path.replace('\\', '/').lowercase()
            when {
                ext == "sld" -> sprites++
                ext in setOf("dds", "png", "webp") && pathLower.contains("terrain") -> terrains++
                ext in setOf("dds", "png", "webp") && pathLower.startsWith("widgetui") -> uiTextures++
                ext in setOf("png", "webp", "dds") -> sprites++
                ext in setOf("pck", "ogg", "opus", "wav", "mp3", "wem") -> audio++
                ext in setOf("wmv", "mp4", "webm") -> videos++
                pathLower.contains("/campaign/") && (ext in setOf("aoe2campaign", "gpv", "aoe2scenario", "json")) -> campaigns++
                ext in setOf("drs", "dat", "nyan", "slp", "smx", "smp") -> archives++
                pathLower.contains("key-value-strings") -> locFiles++
            }
        }
        return AssetInstallState.Ready(
            manifest = manifest,
            spriteCount = sprites,
            terrainCount = terrains,
            audioCount = audio,
            genieArchiveCount = archives,
            storagePath = root.absolutePath,
            campaignCount = campaigns,
            uiTextureCount = uiTextures,
            videoCount = videos,
            localizationStringsCount = locFiles
        )
    }

    private fun classifyExtension(ext: String): String = when (ext) {
        "drs", "dat", "nyan" -> "genie_data"
        "sld", "slp", "smx", "smp" -> "genie_sprite"
        "png", "webp", "dds" -> "texture"
        "pck", "wem", "ogg", "opus", "wav", "mp3" -> "audio"
        "wmv", "mp4", "webm" -> "video"
        "aoe2campaign", "gpv", "aoe2scenario" -> "campaign"
        else -> "misc"
    }
}
