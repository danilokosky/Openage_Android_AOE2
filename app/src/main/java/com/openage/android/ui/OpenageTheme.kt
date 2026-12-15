package com.openage.android.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object OpenagePalette {
    val DeepSlate = Color(0xFF14110D)
    val TimberPanel = Color(0xE8241C14)
    val TimberCard = Color(0xFF302419)
    val BrassBorder = Color(0xFFC99D44)
    val BrassHighlight = Color(0xFFF0CB78)
    val ParchmentText = Color(0xFFEDE1C6)
    val MutedStone = Color(0xFFA99A82)
    val EmeraldReady = Color(0xFF56C271)
    val CrimsonAlert = Color(0xFFD94A38)
    val AzurePlayer = Color(0xFF4A98FF)
}

private val OpenageColorScheme = darkColorScheme(
    primary = OpenagePalette.BrassBorder,
    onPrimary = OpenagePalette.DeepSlate,
    secondary = OpenagePalette.EmeraldReady,
    onSecondary = OpenagePalette.DeepSlate,
    background = OpenagePalette.DeepSlate,
    onBackground = OpenagePalette.ParchmentText,
    surface = OpenagePalette.TimberPanel,
    onSurface = OpenagePalette.ParchmentText,
    error = OpenagePalette.CrimsonAlert
)

@Composable
fun OpenageTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = OpenageColorScheme,
        content = content
    )
}
