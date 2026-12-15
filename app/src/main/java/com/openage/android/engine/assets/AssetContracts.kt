package com.openage.android.engine.assets

import kotlinx.serialization.Serializable
import java.io.File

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
    val schemaVersion: Int = 1,
    val edition: SteamEdition = SteamEdition.AOE2_DE,
    val sourceLabel: String = "Official Steam Extract",
    val installedAtEpochMs: Long = 0L,
    val totalFiles: Int = 0,
    val totalBytes: Long = 0L,
    val files: List<AssetFileEntry> = emptyList()
)

sealed interface AssetInstallState {
    data object Checking : AssetInstallState

    data class NotInstalled(
        val storagePath: String,
        val detail: String = "No Steam asset pack installed yet. Procedural fallback active."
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
        val storagePath: String
    ) : AssetInstallState

    data class Error(
        val message: String,
        val storagePath: String
    ) : AssetInstallState
}

/**
 * Pluggable runtime downloader contract for official Steam-extracted AoE2 assets.
 * Implementations can pull archives from user-configured endpoints, local storage,
 * or custom Steam extraction pipelines without altering the UI or game engine.
 */
interface AssetDownloadSource {
    val id: String
    val displayName: String

    suspend fun fetchInto(
        destinationDir: File,
        onProgress: (AssetInstallState) -> Unit
    ): Result<SteamAssetManifest>
}
