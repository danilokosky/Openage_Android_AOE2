package com.openage.android

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import com.openage.android.audio.SoundManager
import com.openage.android.engine.assets.AssetRepository
import com.openage.android.engine.assets.AssetRepositoryProvider
import com.openage.android.engine.assets.GenieAssetBridge
import com.openage.android.engine.gamestate.GameSimulation
import com.openage.android.renderer.GameSurfaceView
import com.openage.android.renderer.IsometricRenderer
import com.openage.android.renderer.MinimapRenderer
import com.openage.android.ui.OpenageRootScreen
import com.openage.android.ui.OpenageTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private lateinit var assetRepository: AssetRepository
    private lateinit var assetBridge: GenieAssetBridge
    private lateinit var soundManager: SoundManager
    private lateinit var simulation: GameSimulation
    private lateinit var renderer: IsometricRenderer
    private lateinit var minimapRenderer: MinimapRenderer

    private var gameSurfaceView: GameSurfaceView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableImmersiveFullscreen()
        requestNotificationPermissionIfNeeded()

        assetRepository = AssetRepositoryProvider.get(applicationContext)
        assetBridge = GenieAssetBridge(assetRepository.assetsRootDir)
        soundManager = SoundManager()
        simulation = GameSimulation(seed = 1453L).apply {
            onSound = { event -> soundManager.play(event) }
        }
        renderer = IsometricRenderer(assetBridge)
        minimapRenderer = MinimapRenderer()

        lifecycleScope.launch {
            assetRepository.scanInstalledAssets()
            assetBridge.reloadMetadata()
            soundManager.attachWwiseIndex(assetBridge.wwiseIndex, cacheDir)
            renderer.invalidateTerrainCache()
        }

        setContent {
            OpenageTheme {
                OpenageRootScreen(
                    simulation = simulation,
                    renderer = renderer,
                    minimapRenderer = minimapRenderer,
                    assetRepository = assetRepository,
                    assetBridge = assetBridge,
                    soundManager = soundManager,
                    onSurfaceCreated = { surface ->
                        gameSurfaceView = surface
                        surface.startLoop()
                    }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        enableImmersiveFullscreen()
        gameSurfaceView?.startLoop()
        soundManager.startMusicIfAvailable()
    }

    override fun onPause() {
        super.onPause()
        gameSurfaceView?.stopLoop()
        soundManager.stopMusic()
    }

    override fun onDestroy() {
        super.onDestroy()
        gameSurfaceView?.stopLoop()
        renderer.release()
        minimapRenderer.release()
        soundManager.release()
    }

    private fun enableImmersiveFullscreen() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                ActivityCompat.requestPermissions(
                    this,
                    arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                    1001
                )
            }
        }
    }
}
