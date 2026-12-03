package com.example.filemanager.ui.viewers

import androidx.compose.runtime.Composable
import java.io.File

/**
 * Full-screen wrapper hosting the interactive Hex Editor component
 */
@Composable
fun HexViewerScreen(
    file: File,
    onBack: () -> Unit,
    onOpenTextViewer: ((File) -> Unit)? = null
) {
    HexEditorComponent(
        file = file,
        onClose = onBack,
        onOpenTextViewer = onOpenTextViewer
    )
}
