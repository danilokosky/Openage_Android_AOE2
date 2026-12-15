package com.openage.android.engine.assets

import kotlinx.serialization.Serializable
import java.io.File

object ClassicPackDefaults {
    const val FILE_ID: String = "1tZ_cvSekEqoAvZxerm5-eb7KbGKWyF4p"
    const val SHARE_URL: String = "https://drive.google.com/file/d/1tZ_cvSekEqoAvZxerm5-eb7KbGKWyF4p/view?usp=drivesdk"
    const val EXPECTED_SHA256: String = "9e8a0f12811ff3186610b5054d6ea7ef50661070ef0caa4b800dce47093ac6d1"
    const val PACK_LABEL: String = "Pacote Clássico AoE2:DE (Age of Kings)"
}

@Serializable
enum class SteamEdition(val displayName: String) {
    AOE2_DE("Age of Empires II: Definitive Edition (Steam)"),
    AOE2_HD("Age of Empires II: HD Edition (Steam)"),
    AOE2_AOC("Age of Empires II: The Conquerors"),
    OPENAGE_MODPACK("openage Converted Modpack")
}

@Serializable
data class AssetFileEntry(
    val relativePath: String,
    val sha256: String = "",
    val sizeBytes: Long = 0L,
    val category: String = "misc"
)

@Serializable
data class SteamAssetManifest(
    val schemaVersion: Int = 2,
    val edition: SteamEdition = SteamEdition.AOE2_DE,
    val sourceLabel: String = ClassicPackDefaults.PACK_LABEL,
    val installedAtEpochMs: Long = 0L,
    val totalFiles: Int = 0,
    val totalBytes: Long = 0L,
    val files: List<AssetFileEntry> = emptyList()
)

sealed interface AssetInstallState {
    data object Checking : AssetInstallState

    data class NotInstalled(
        val storagePath: String,
        val detail: String = "Pacote de assets oficiais ainda não baixado. Modo procedural ativo."
    ) : AssetInstallState

    data class Downloading(
        val progress: Float,
        val bytesDownloaded: Long,
        val totalBytes: Long,
        val currentFile: String
    ) : AssetInstallState

    data class Extracting(
        val progress: Float,
        val currentEntry: String
    ) : AssetInstallState

    data class Verifying(
        val currentFile: String
    ) : AssetInstallState

    data class Ready(
        val manifest: SteamAssetManifest,
        val spriteCount: Int,
        val terrainCount: Int,
        val audioCount: Int,
        val genieArchiveCount: Int,
        val storagePath: String,
        val campaignCount: Int = 0,
        val uiTextureCount: Int = 0,
        val videoCount: Int = 0,
        val localizationStringsCount: Int = 0
    ) : AssetInstallState

    data class Error(
        val message: String,
        val storagePath: String
    ) : AssetInstallState
}

/**
 * Pluggable runtime downloader contract for official Steam-extracted AoE2 assets.
 */
interface AssetDownloadSource {
    val id: String
    val displayName: String

    suspend fun fetchInto(
        destinationDir: File,
        onProgress: (AssetInstallState) -> Unit
    ): Result<SteamAssetManifest>
}
