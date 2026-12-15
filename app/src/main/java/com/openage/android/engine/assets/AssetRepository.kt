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
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

/**
 * Manages runtime storage, HTTPS streaming download, Zip-Slip-safe extraction,
 * SHA-256 verification, and inspection of official Steam-extracted AoE2 assets on Android.
 */
class AssetRepository(private val context: Context) {

    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val _state = MutableStateFlow<AssetInstallState>(AssetInstallState.Checking)
    val state: StateFlow<AssetInstallState> = _state.asStateFlow()

    val assetsRootDir: File
        get() {
            val base = context.getExternalFilesDir("openage_assets")
                ?: File(context.filesDir, "openage_assets")
            if (!base.exists()) base.mkdirs()
            return base
        }

    private val manifestFile: File
        get() = File(assetsRootDir, "manifest.json")

    suspend fun scanInstalledAssets(): AssetInstallState = withContext(Dispatchers.IO) {
        _state.value = AssetInstallState.Checking
        val root = assetsRootDir
        val existingFiles = root.walkTopDown()
            .filter { it.isFile && it.name != "manifest.json" && !it.name.endsWith(".tmp") }
            .toList()

        if (existingFiles.isEmpty()) {
            val notInstalled = AssetInstallState.NotInstalled(storagePath = root.absolutePath)
            _state.value = notInstalled
            return@withContext notInstalled
        }

        val manifest = loadOrBuildManifest(root, existingFiles)
        val ready = buildReadyState(root, manifest, existingFiles)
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
                        message = err.message ?: "Failed to download Steam asset pack.",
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
                    message = e.message ?: "Unexpected runtime asset error.",
                    storagePath = assetsRootDir.absolutePath
                )
                _state.value = failed
                Result.failure(e)
            }
        }

    /**
     * Reusable HTTPS zip downloader with streaming progress and optional SHA-256 verification.
     * Ready to be invoked by any official Steam asset source configured in the next step.
     */
    suspend fun downloadAndExtractZip(
        url: String,
        expectedSha256: String? = null,
        edition: SteamEdition = SteamEdition.AOE2_DE,
        sourceLabel: String = "Official Steam Extract"
    ): Result<AssetInstallState> = withContext(Dispatchers.IO) {
        val root = assetsRootDir
        val tempZip = File(root, "steam_assets_download.zip.tmp")
        try {
            val request = Request.Builder().url(url).build()
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    error("HTTP ${response.code}: unable to download asset archive.")
                }
                val body = response.body ?: error("Empty download response body.")
                val totalBytes = body.contentLength()
                val digest = MessageDigest.getInstance("SHA-256")

                body.byteStream().use { input ->
                    FileOutputStream(tempZip).use { output ->
                        val buffer = ByteArray(64 * 1024)
                        var downloaded = 0L
                        var lastEmit = 0L
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                            digest.update(buffer, 0, read)
                            downloaded += read

                            val now = System.currentTimeMillis()
                            if (now - lastEmit >= 120L) {
                                lastEmit = now
                                val progress = if (totalBytes > 0L) {
                                    (downloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
                                } else {
                                    0f
                                }
                                _state.value = AssetInstallState.Downloading(
                                    progress = progress,
                                    bytesDownloaded = downloaded,
                                    totalBytes = totalBytes,
                                    currentFile = tempZip.name
                                )
                            }
                        }
                    }
                }

                if (!expectedSha256.isNullOrBlank()) {
                    _state.value = AssetInstallState.Verifying(tempZip.name)
                    val actualHex = digest.digest().joinToString("") { "%02x".format(it) }
                    if (!actualHex.equals(expectedSha256.trim(), ignoreCase = true)) {
                        error("Checksum mismatch for downloaded asset archive.")
                    }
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
            _state.value = ready
            Result.success(ready)
        } catch (e: Exception) {
            if (tempZip.exists()) tempZip.delete()
            val failed = AssetInstallState.Error(
                message = e.message ?: "Failed to install asset archive.",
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

    fun extractZipSafely(zipFile: File, targetDir: File) {
        val canonicalTarget = targetDir.canonicalPath + File.separator
        var extractedCount = 0

        ZipInputStream(BufferedInputStream(FileInputStream(zipFile))).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                val outFile = File(targetDir, entry.name)
                val canonicalOut = outFile.canonicalPath
                if (!canonicalOut.startsWith(canonicalTarget)) {
                    throw SecurityException("Blocked unsafe ZIP entry path: ${entry.name}")
                }
                if (entry.isDirectory) {
                    outFile.mkdirs()
                } else {
                    outFile.parentFile?.mkdirs()
                    FileOutputStream(outFile).use { fos ->
                        zis.copyTo(fos, bufferSize = 32 * 1024)
                    }
                    extractedCount++
                    if (extractedCount % 8 == 0) {
                        _state.value = AssetInstallState.Extracting(
                            progress = -1f,
                            currentEntry = entry.name
                        )
                    }
                }
                zis.closeEntry()
            }
        }
    }

    private fun loadOrBuildManifest(root: File, files: List<File>): SteamAssetManifest {
        if (manifestFile.exists()) {
            runCatching {
                return json.decodeFromString<SteamAssetManifest>(manifestFile.readText())
            }
        }
        return buildManifestFromFiles(root, files, SteamEdition.AOE2_DE, "Local Steam Extract")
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
        for (f in files) {
            val ext = f.extension.lowercase()
            val pathLower = f.relativeTo(root).path.lowercase()
            when {
                ext in setOf("drs", "dat", "nyan", "slp", "smx", "smp") -> archives++
                ext in setOf("ogg", "opus", "wav", "mp3") -> audio++
                ext in setOf("png", "webp", "dds") && pathLower.contains("terrain") -> terrains++
                ext in setOf("png", "webp", "dds") -> sprites++
            }
        }
        return AssetInstallState.Ready(
            manifest = manifest,
            spriteCount = sprites,
            terrainCount = terrains,
            audioCount = audio,
            genieArchiveCount = archives,
            storagePath = root.absolutePath
        )
    }

    private fun classifyExtension(ext: String): String = when (ext) {
        "drs", "dat", "nyan" -> "genie_data"
        "slp", "smx", "smp" -> "genie_sprite"
        "png", "webp", "dds" -> "texture"
        "ogg", "opus", "wav", "mp3" -> "audio"
        else -> "misc"
    }
}
