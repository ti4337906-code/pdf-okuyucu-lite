package com.notdefterim.lite

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.RectF
import android.net.Uri
import android.os.Bundle
import android.view.HapticFeedbackConstants
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.CallMerge
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BorderColor
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Compress
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.DriveFileMove
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.ViewAgenda
import androidx.compose.material.icons.filled.ViewCarousel
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

private sealed class LibraryFilter {
    data object All : LibraryFilter()
    data object Favorites : LibraryFilter()
    data class Folder(val name: String) : LibraryFilter()
}

private data class ActivePdfSession(
    val path: String,
    val title: String,
    val openedExternally: Boolean
)

class MainActivity : ComponentActivity() {
    private val incomingPdfUri = mutableStateOf<Uri?>(null)
    private val incomingTrigger = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT
            ),
            navigationBarStyle = SystemBarStyle.auto(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT
            )
        )

        val launchedFromHistory = (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0
        if (!launchedFromHistory) {
            handleViewIntent(intent)
        }

        setContent {
            val darkTheme = isSystemInDarkTheme()
            val scheme = if (darkTheme) {
                darkColorScheme(
                    primary = Color(0xFFEF5350),
                    background = Color(0xFF11110F),
                    surface = Color(0xFF1A1A18),
                    surfaceVariant = Color(0xFF262623),
                    onBackground = Color(0xFFE0DACC),
                    onSurface = Color(0xFFE0DACC)
                )
            } else {
                lightColorScheme(
                    primary = Color(0xFFD93829),
                    background = Color(0xFFF6F6F8),
                    surface = Color(0xFFFFFFFF),
                    surfaceVariant = Color(0xFFECECF0)
                )
            }
            MaterialTheme(colorScheme = scheme) {
                LiteAppRoot(
                    incomingUri = incomingPdfUri.value,
                    incomingSeq = incomingTrigger.intValue,
                    onConsumedIncoming = { incomingPdfUri.value = null },
                    onExitApp = { finish() }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleViewIntent(intent)
    }

    private fun handleViewIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_VIEW) {
            val uri = intent.data ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
            if (uri != null) {
                incomingPdfUri.value = uri
                incomingTrigger.intValue++
            }
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        PdfLiteEngine.handleTrimMemory(level)
    }

    override fun onLowMemory() {
        super.onLowMemory()
        PdfLiteEngine.clearMemoryCaches()
    }
}

@Composable
private fun LiteAppRoot(
    incomingUri: Uri?,
    incomingSeq: Int,
    onConsumedIncoming: () -> Unit,
    onExitApp: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var activeSession by remember { mutableStateOf<ActivePdfSession?>(null) }
    var isImporting by remember { mutableStateOf(false) }
    var recents by remember { mutableStateOf(PdfLiteEngine.loadRecents(context)) }
    var folders by remember { mutableStateOf(PdfLiteEngine.loadFolders(context)) }

    fun refreshLibrary() {
        recents = PdfLiteEngine.loadRecents(context)
        folders = PdfLiteEngine.loadFolders(context)
    }

    // One-time v10 startup migration & orphan cleanup
    LaunchedEffect(Unit) {
        PdfLiteEngine.runStartupMaintenance(context)
        refreshLibrary()
    }

    // Handle external ACTION_VIEW PDF intent (keyed ONLY on incomingSeq so consuming URI never cancels import!)
    LaunchedEffect(incomingSeq) {
        if (incomingSeq == 0) return@LaunchedEffect
        val uri = incomingUri ?: return@LaunchedEffect
        onConsumedIncoming()
        isImporting = true
        try {
            val imported = PdfLiteEngine.importPdfUri(context, uri)
            if (imported != null) {
                val (path, title) = imported
                val meta = PdfLiteEngine.getOrBuildMeta(context, path)
                PdfLiteEngine.saveRecent(context, title, path, meta.pageCount)
                refreshLibrary()
                activeSession = ActivePdfSession(path, title, openedExternally = true)
            } else {
                Toast.makeText(context, "PDF açılamadı veya geçersiz dosya", Toast.LENGTH_LONG).show()
            }
        } finally {
            isImporting = false
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        val session = activeSession
        if (session == null) {
            HomeScreen(
                recents = recents,
                folders = folders,
                onRefresh = { refreshLibrary() },
                onImportUri = { uri ->
                    scope.launch {
                        isImporting = true
                        try {
                            val imported = PdfLiteEngine.importPdfUri(context, uri)
                            if (imported != null) {
                                val (path, title) = imported
                                val meta = PdfLiteEngine.getOrBuildMeta(context, path)
                                PdfLiteEngine.saveRecent(context, title, path, meta.pageCount)
                                refreshLibrary()
                                activeSession = ActivePdfSession(path, title, openedExternally = false)
                            } else {
                                Toast.makeText(context, "PDF içe aktarılamadı (geçersiz başlık veya yetersiz alan)", Toast.LENGTH_LONG).show()
                            }
                        } finally {
                            isImporting = false
                        }
                    }
                },
                onOpenRecent = { item ->
                    activeSession = ActivePdfSession(item.path, item.title, openedExternally = false)
                }
            )
        } else {
            key(session.path) {
                ReaderScreen(
                    pdfPath = session.path,
                    pdfTitle = session.title,
                    openedExternally = session.openedExternally,
                    onBackToHome = {
                        refreshLibrary()
                        if (session.openedExternally) {
                            onExitApp()
                        } else {
                            activeSession = null
                        }
                    }
                )
            }
        }

        // Importing overlay for large PDFs from WhatsApp / Files
        if (isImporting) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.45f)),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    tonalElevation = 8.dp
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 3.dp)
                        Text("PDF hazırlanıyor...", fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
    }
}

// =============================================================================
// HOME SCREEN
// =============================================================================
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HomeScreen(
    recents: List<RecentPdf>,
    folders: List<String>,
    onRefresh: () -> Unit,
    onImportUri: (Uri) -> Unit,
    onOpenRecent: (RecentPdf) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var searchQuery by remember { mutableStateOf("") }
    var activeFilter by remember { mutableStateOf<LibraryFilter>(LibraryFilter.All) }
    var sortMode by remember { mutableStateOf(SortMode.RECENT) }
    var sortAscending by remember { mutableStateOf(false) }
    var showSortMenu by remember { mutableStateOf(false) }

    var sheetPdf by remember { mutableStateOf<RecentPdf?>(null) }
    var renameTarget by remember { mutableStateOf<RecentPdf?>(null) }
    var folderMoveTarget by remember { mutableStateOf<RecentPdf?>(null) }
    var showNewFolderDialog by remember { mutableStateOf(false) }
    var deleteFolderTarget by remember { mutableStateOf<String?>(null) }
    var showMergeDialog by remember { mutableStateOf(false) }
    var compressTarget by remember { mutableStateOf<RecentPdf?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) onImportUri(uri)
    }

    val filtered = remember(recents, searchQuery, activeFilter, sortMode, sortAscending) {
        val q = searchQuery.trim().lowercase(Locale.forLanguageTag("tr-TR"))
        val base = recents.filter { item ->
            val matchFilter = when (val f = activeFilter) {
                LibraryFilter.All -> true
                LibraryFilter.Favorites -> item.isFavorite
                is LibraryFilter.Folder -> item.folder == f.name
            }
            val matchSearch = q.isEmpty() || item.title.lowercase(Locale.forLanguageTag("tr-TR")).contains(q)
            matchFilter && matchSearch
        }
        val sorted = when (sortMode) {
            SortMode.RECENT -> base.sortedByDescending { it.openedAtMs }
            SortMode.SIZE -> base.sortedByDescending { it.fileSizeBytes }
            SortMode.ALPHA -> base.sortedBy { it.title.lowercase(Locale.forLanguageTag("tr-TR")) }
        }
        if (sortAscending) sorted.reversed() else sorted
    }

    Scaffold(
        floatingActionButton = {
            FloatingActionButton(
                onClick = { picker.launch(arrayOf("application/pdf")) },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = Color.White
            ) {
                Icon(Icons.Default.Add, contentDescription = "PDF Aç")
            }
        }
    ) { innerPad ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPad)
                .padding(horizontal = 16.dp)
        ) {
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "PDF Okuyucu",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                if (recents.size >= 2) {
                    IconButton(onClick = { showMergeDialog = true }) {
                        Icon(Icons.AutoMirrored.Filled.CallMerge, contentDescription = "PDF Birleştir")
                    }
                }
                Box {
                    IconButton(onClick = { showSortMenu = true }) {
                        Icon(Icons.AutoMirrored.Filled.Sort, contentDescription = "Sırala")
                    }
                    DropdownMenu(expanded = showSortMenu, onDismissRequest = { showSortMenu = false }) {
                        DropdownMenuItem(
                            text = { Text(if (sortMode == SortMode.RECENT) "• Son Açılan" else "Son Açılan") },
                            onClick = {
                                if (sortMode == SortMode.RECENT) sortAscending = !sortAscending else {
                                    sortMode = SortMode.RECENT; sortAscending = false
                                }
                                showSortMenu = false
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(if (sortMode == SortMode.SIZE) "• Dosya Boyutu" else "Dosya Boyutu") },
                            onClick = {
                                if (sortMode == SortMode.SIZE) sortAscending = !sortAscending else {
                                    sortMode = SortMode.SIZE; sortAscending = false
                                }
                                showSortMenu = false
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(if (sortMode == SortMode.ALPHA) "• Alfabetik (A-Z)" else "Alfabetik (A-Z)") },
                            onClick = {
                                if (sortMode == SortMode.ALPHA) sortAscending = !sortAscending else {
                                    sortMode = SortMode.ALPHA; sortAscending = false
                                }
                                showSortMenu = false
                            }
                        )
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = { Text(if (sortAscending) "Sıralamayı Tersine Çevir (Artan)" else "Sıralamayı Tersine Çevir (Azalan)") },
                            onClick = { sortAscending = !sortAscending; showSortMenu = false }
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            // Rounded search pill
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Default.Search,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Box(modifier = Modifier.weight(1f)) {
                        if (searchQuery.isEmpty()) {
                            Text(
                                "Belgelerde ara...",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 14.sp
                            )
                        }
                        BasicTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            singleLine = true,
                            textStyle = TextStyle(
                                color = MaterialTheme.colorScheme.onSurface,
                                fontSize = 14.sp
                            ),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Default.Close, contentDescription = "Temizle", modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            // Filter chips row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterChip(
                    selected = activeFilter == LibraryFilter.All,
                    onClick = { activeFilter = LibraryFilter.All },
                    label = { Text("Tümü") }
                )
                FilterChip(
                    selected = activeFilter == LibraryFilter.Favorites,
                    onClick = { activeFilter = LibraryFilter.Favorites },
                    label = { Text("Yıldızlı") },
                    leadingIcon = { Icon(Icons.Default.Star, contentDescription = null, modifier = Modifier.size(16.dp)) }
                )
                for (folder in folders) {
                    val isSel = activeFilter == LibraryFilter.Folder(folder)
                    FilterChip(
                        selected = isSel,
                        onClick = { activeFilter = LibraryFilter.Folder(folder) },
                        label = { Text(folder) },
                        leadingIcon = { Icon(Icons.Default.Folder, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        trailingIcon = if (isSel) {
                            {
                                Icon(
                                    Icons.Default.Close,
                                    contentDescription = "Klasörü Sil",
                                    modifier = Modifier
                                        .size(16.dp)
                                        .clickable { deleteFolderTarget = folder }
                                )
                            }
                        } else null
                    )
                }
                FilterChip(
                    selected = false,
                    onClick = { showNewFolderDialog = true },
                    label = { Text("+ Klasör") },
                    leadingIcon = { Icon(Icons.Default.CreateNewFolder, contentDescription = null, modifier = Modifier.size(16.dp)) }
                )
            }

            Spacer(Modifier.height(8.dp))

            if (filtered.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            Icons.Default.Description,
                            contentDescription = null,
                            modifier = Modifier.size(56.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                        )
                        Spacer(Modifier.height(12.dp))
                        if (recents.isEmpty()) {
                            Text("Henüz PDF açılmadı", fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "Sağ alttaki + düğmesine basarak bir PDF seçin",
                                fontSize = 13.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            Text("Eşleşen belge bulunamadı", fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.height(8.dp))
                            OutlinedButton(onClick = {
                                searchQuery = ""
                                activeFilter = LibraryFilter.All
                            }) {
                                Text("Filtreyi Temizle")
                            }
                        }
                    }
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 88.dp)
                ) {
                    items(filtered, key = { it.path }) { item ->
                        PdfLibraryCard(
                            item = item,
                            onClick = { onOpenRecent(item) },
                            onMoreClick = { sheetPdf = item },
                            onToggleFav = {
                                PdfLiteEngine.toggleFavorite(context, item.path)
                                onRefresh()
                            }
                        )
                    }
                }
            }
        }
    }

    // File actions bottom sheet
    sheetPdf?.let { target ->
        ModalBottomSheet(
            onDismissRequest = { sheetPdf = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ) {
            Column(modifier = Modifier.padding(bottom = 24.dp)) {
                Text(
                    target.title,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                )
                HorizontalDivider()
                SheetActionRow(Icons.Default.Edit, "Yeniden Adlandır") {
                    sheetPdf = null
                    renameTarget = target
                }
                SheetActionRow(Icons.Default.DriveFileMove, "Klasöre Taşı") {
                    sheetPdf = null
                    folderMoveTarget = target
                }
                SheetActionRow(
                    if (target.isFavorite) Icons.Default.StarBorder else Icons.Default.Star,
                    if (target.isFavorite) "Yıldızı Kaldır" else "Yıldızla"
                ) {
                    PdfLiteEngine.toggleFavorite(context, target.path)
                    sheetPdf = null
                    onRefresh()
                }
                SheetActionRow(Icons.Default.Compress, "PDF Sıkıştır (Ultra)") {
                    sheetPdf = null
                    compressTarget = target
                }
                SheetActionRow(Icons.Default.Share, "Paylaş") {
                    sheetPdf = null
                    PdfLiteEngine.sharePdf(context, target.path, target.title)
                }
                SheetActionRow(Icons.Default.Print, "Yazdır") {
                    sheetPdf = null
                    PdfLiteEngine.printPdf(context, target.path, target.title)
                }
                SheetActionRow(Icons.Default.Delete, "Kütüphaneden Sil", tint = Color(0xFFDC2626)) {
                    PdfLiteEngine.deletePdf(context, target.path)
                    sheetPdf = null
                    onRefresh()
                }
            }
        }
    }

    // Rename dialog
    renameTarget?.let { target ->
        var text by remember(target.path) { mutableStateOf(target.title) }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Yeniden Adlandır") },
            text = {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                    label = { Text("Belge Adı") }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (text.isNotBlank()) {
                        PdfLiteEngine.renameRecent(context, target.path, text)
                        onRefresh()
                    }
                    renameTarget = null
                }) { Text("Kaydet") }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text("İptal") }
            }
        )
    }

    // Move to folder dialog
    folderMoveTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { folderMoveTarget = null },
            title = { Text("Klasör Seç") },
            text = {
                Column {
                    TextButton(onClick = {
                        PdfLiteEngine.setPdfFolder(context, target.path, "")
                        onRefresh()
                        folderMoveTarget = null
                    }) { Text("Klasörsüz (Tümü)") }
                    for (f in folders) {
                        TextButton(onClick = {
                            PdfLiteEngine.setPdfFolder(context, target.path, f)
                            onRefresh()
                            folderMoveTarget = null
                        }) { Text(if (target.folder == f) "✓ $f" else f) }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { folderMoveTarget = null }) { Text("Kapat") }
            }
        )
    }

    // Create folder dialog
    if (showNewFolderDialog) {
        var name by remember { mutableStateOf("") }
        var errorMsg by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { showNewFolderDialog = false },
            title = { Text("Yeni Klasör") },
            text = {
                Column {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it; errorMsg = null },
                        singleLine = true,
                        label = { Text("Klasör Adı") },
                        isError = errorMsg != null
                    )
                    if (errorMsg != null) {
                        Text(errorMsg!!, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val ok = PdfLiteEngine.addFolder(context, name)
                    if (ok) {
                        onRefresh()
                        showNewFolderDialog = false
                    } else {
                        errorMsg = "Geçersiz veya zaten var olan klasör adı"
                    }
                }) { Text("Oluştur") }
            },
            dismissButton = {
                TextButton(onClick = { showNewFolderDialog = false }) { Text("İptal") }
            }
        )
    }

    // Delete folder confirmation
    deleteFolderTarget?.let { fName ->
        AlertDialog(
            onDismissRequest = { deleteFolderTarget = null },
            title = { Text("Klasörü Sil") },
            text = { Text("\"$fName\" klasörü silinecek. İçindeki PDF'ler silinmez, Tümü listesinde kalır.") },
            confirmButton = {
                TextButton(onClick = {
                    PdfLiteEngine.deleteFolder(context, fName)
                    if (activeFilter == LibraryFilter.Folder(fName)) activeFilter = LibraryFilter.All
                    onRefresh()
                    deleteFolderTarget = null
                }) { Text("Sil", color = Color(0xFFDC2626)) }
            },
            dismissButton = {
                TextButton(onClick = { deleteFolderTarget = null }) { Text("İptal") }
            }
        )
    }

    compressTarget?.let { target ->
        CompressPdfDialog(
            pdfPath = target.path,
            pdfTitle = target.title,
            onDismiss = { compressTarget = null }
        )
    }

    // Merge PDFs dialog with Up/Down ordering + progress
    if (showMergeDialog) {
        val selectedOrder = remember { mutableStateListOf<RecentPdf>() }
        var outName by remember { mutableStateOf("Birlesik_PDF") }
        var merging by remember { mutableStateOf(false) }
        var mergeDone by remember { mutableIntStateOf(0) }
        var mergeTotal by remember { mutableIntStateOf(0) }

        AlertDialog(
            onDismissRequest = { if (!merging) showMergeDialog = false },
            title = { Text("PDF Birleştir") },
            text = {
                Column(modifier = Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState())) {
                    OutlinedTextField(
                        value = outName,
                        onValueChange = { outName = it },
                        singleLine = true,
                        label = { Text("Çıktı Dosya Adı") },
                        enabled = !merging,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(10.dp))
                    if (merging) {
                        Text("Birleştiriliyor: $mergeDone / $mergeTotal sayfa", fontSize = 13.sp)
                        Spacer(Modifier.height(6.dp))
                        LinearProgressIndicator(
                            progress = { if (mergeTotal > 0) mergeDone.toFloat() / mergeTotal else 0f },
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        Text("En az 2 PDF seçin (sırayı oklarla değiştirin):", fontSize = 12.sp)
                        Spacer(Modifier.height(6.dp))
                        for (item in recents) {
                            val idx = selectedOrder.indexOfFirst { it.path == item.path }
                            val checked = idx >= 0
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        if (checked) selectedOrder.removeAt(idx) else selectedOrder.add(item)
                                    }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(checked = checked, onCheckedChange = {
                                    if (it && !checked) selectedOrder.add(item)
                                    else if (!it && checked) selectedOrder.removeAt(idx)
                                })
                                Text(
                                    if (checked) "${idx + 1}. ${item.title}" else item.title,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                    fontSize = 13.sp
                                )
                                if (checked) {
                                    IconButton(
                                        onClick = {
                                            if (idx > 0) {
                                                val moved = selectedOrder.removeAt(idx)
                                                selectedOrder.add(idx - 1, moved)
                                            }
                                        },
                                        enabled = idx > 0,
                                        modifier = Modifier.size(28.dp)
                                    ) { Icon(Icons.Default.KeyboardArrowUp, contentDescription = "Yukarı", modifier = Modifier.size(18.dp)) }
                                    IconButton(
                                        onClick = {
                                            if (idx < selectedOrder.lastIndex) {
                                                val moved = selectedOrder.removeAt(idx)
                                                selectedOrder.add(idx + 1, moved)
                                            }
                                        },
                                        enabled = idx < selectedOrder.lastIndex,
                                        modifier = Modifier.size(28.dp)
                                    ) { Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Aşağı", modifier = Modifier.size(18.dp)) }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !merging && selectedOrder.size >= 2,
                    onClick = {
                        merging = true
                        scope.launch {
                            val uri = PdfLiteEngine.mergePdfs(
                                context,
                                selectedOrder.map { it.path },
                                outName
                            ) { d, t ->
                                mergeDone = d
                                mergeTotal = t
                            }
                            merging = false
                            showMergeDialog = false
                            Toast.makeText(
                                context,
                                if (uri != null) "İndirilenler klasörüne kaydedildi" else "Birleştirme başarısız",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    }
                ) { Text("Birleştir") }
            },
            dismissButton = {
                TextButton(enabled = !merging, onClick = { showMergeDialog = false }) { Text("İptal") }
            }
        )
    }
}

@Composable
private fun PdfLibraryCard(
    item: RecentPdf,
    onClick: () -> Unit,
    onMoreClick: () -> Unit,
    onToggleFav: () -> Unit
) {
    val context = LocalContext.current
    var thumb by remember(item.path) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(item.path) {
        thumb = PdfLiteEngine.getOrRenderThumbnail(context, item.path)
    }

    val progress = if (item.pageCount > 1) {
        ((item.lastPage + 1).toFloat() / item.pageCount.toFloat()).coerceIn(0f, 1f)
    } else 0f

    Surface(
        shape = RoundedCornerShape(16.dp),
        tonalElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .width(52.dp)
                    .height(68.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                if (thumb != null && !thumb!!.isRecycled) {
                    Image(
                        bitmap = thumb!!.asImageBitmap(),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(Icons.Default.Description, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    item.title,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    fontSize = 15.sp
                )
                Spacer(Modifier.height(4.dp))
                val metaText = buildString {
                    if (item.pageCount > 0) append("${item.lastPage + 1}/${item.pageCount} syf")
                    if (item.fileSizeBytes > 0L) {
                        if (isNotEmpty()) append(" • ")
                        append(PdfLiteEngine.formatSize(item.fileSizeBytes))
                    }
                    if (item.folder.isNotBlank()) {
                        if (isNotEmpty()) append(" • ")
                        append(item.folder)
                    }
                }
                Text(metaText, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (progress > 0f) {
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp)
                            .clip(RoundedCornerShape(2.dp))
                    )
                }
            }
            IconButton(onClick = onToggleFav) {
                Icon(
                    if (item.isFavorite) Icons.Default.Star else Icons.Default.StarBorder,
                    contentDescription = "Favori",
                    tint = if (item.isFavorite) Color(0xFFF59E0B) else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = onMoreClick) {
                Icon(Icons.Default.MoreVert, contentDescription = "Seçenekler")
            }
        }
    }
}

@Composable
private fun SheetActionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = tint)
        Spacer(Modifier.width(16.dp))
        Text(label, color = tint, fontSize = 15.sp)
    }
}

// =============================================================================
// READER SCREEN (120Hz, Finger Highlight, Offline OCR, TTS, VLM Share, Immersive)
// =============================================================================
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReaderScreen(
    pdfPath: String,
    pdfTitle: String,
    openedExternally: Boolean,
    onBackToHome: () -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    var pageCount by remember { mutableIntStateOf(0) }
    var pageRatios by remember { mutableStateOf<List<Float>>(emptyList()) }
    var activePageIdx by remember { mutableIntStateOf(0) }
    var metaLoaded by remember { mutableStateOf(false) }

    var chromeVisible by remember { mutableStateOf(true) }
    var darkInvert by remember { mutableStateOf(false) }
    var singlePageMode by remember { mutableStateOf(false) }
    var keepScreenOn by remember { mutableStateOf(false) }
    var zoomLevel by remember { mutableFloatStateOf(1f) }

    // Pure Read-Only default; Finger Highlighter toggled with 1 tap!
    var drawEnabled by remember { mutableStateOf(false) }
    var isHighlighter by remember { mutableStateOf(true) }
    var isEraser by remember { mutableStateOf(false) }
    var penColor by remember { mutableIntStateOf(0x66FACC15) } // Warm translucent yellow highlighter
    var strokes by remember { mutableStateOf<List<LiteStroke>>(emptyList()) }

    // Optimization & security state
    var optProgress by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var securityReport by remember { mutableStateOf<PdfSecurityReport?>(null) }
    var showSecurityBanner by remember { mutableStateOf(false) }
    var showSecurityDialog by remember { mutableStateOf(false) }

    // Scrollbar auto-hide state
    var scrollbarVisible by remember { mutableStateOf(false) }
    var scrollTick by remember { mutableIntStateOf(0) }
    var trackHeightPx by remember { mutableFloatStateOf(1f) }

    // Search + Offline OCR Search state
    var searchOpen by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var searchHits by remember { mutableStateOf<List<SearchHit>>(emptyList()) }
    var searchIdx by remember { mutableIntStateOf(0) }
    var isSearching by remember { mutableStateOf(false) }
    var isOcrSearching by remember { mutableStateOf(false) }
    var ocrSearchProgress by remember { mutableStateOf("") }
    var ocrSearchJob by remember { mutableStateOf<Job?>(null) }

    // Page Text / Offline OCR / TTS / VLM Bottom Sheet
    var showTextOcrSheet by remember { mutableStateOf(false) }
    var pageTextLoading by remember { mutableStateOf(false) }
    var pageTextResult by remember { mutableStateOf<PageTextResult?>(null) }
    var isExportingVlm by remember { mutableStateOf(false) }

    // Menus & Dialogs
    var showOverflowMenu by remember { mutableStateOf(false) }
    var showJumpDialog by remember { mutableStateOf(false) }
    var showSplitDialog by remember { mutableStateOf(false) }
    var showCompressDialog by remember { mutableStateOf(false) }

    // View reference & triggers
    var readerViewRef by remember { mutableStateOf<PdfReaderView?>(null) }
    var renderEpoch by remember { mutableIntStateOf(0) }

    // True Immersive Mode via WindowInsetsControllerCompat
    DisposableEffect(chromeVisible) {
        val window = (context as? Activity)?.window
        if (window != null) {
            val controller = WindowCompat.getInsetsController(window, view)
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (chromeVisible) {
                controller.show(WindowInsetsCompat.Type.systemBars())
            } else {
                controller.hide(WindowInsetsCompat.Type.systemBars())
            }
        }
        onDispose {
            val w = (context as? Activity)?.window
            if (w != null) {
                WindowCompat.getInsetsController(w, view).show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    // Keep screen on toggle
    DisposableEffect(keepScreenOn) {
        val window = (context as? Activity)?.window
        if (keepScreenOn) window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    // Flush last page on ON_STOP / onDispose
    DisposableEffect(lifecycleOwner, pdfPath) {
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP && metaLoaded) {
                PdfLiteEngine.saveLastPage(context, pdfPath, activePageIdx)
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(obs)
            if (metaLoaded) PdfLiteEngine.saveLastPage(context, pdfPath, activePageIdx)
        }
    }

    // System Back Button / Gesture handling
    BackHandler {
        when {
            showTextOcrSheet -> {
                showTextOcrSheet = false
            }
            searchOpen -> {
                ocrSearchJob?.cancel()
                searchOpen = false
                searchQuery = ""
                searchHits = emptyList()
                readerViewRef?.clearHighlight()
            }
            drawEnabled -> {
                drawEnabled = false
            }
            else -> {
                if (metaLoaded) PdfLiteEngine.saveLastPage(context, pdfPath, activePageIdx)
                onBackToHome()
            }
        }
    }

    // Initial load: meta, saved page, strokes, security report, background WebP optimizer
    LaunchedEffect(pdfPath) {
        val meta = PdfLiteEngine.getOrBuildMeta(context, pdfPath)
        val savedPage = PdfLiteEngine.loadLastPage(context, pdfPath).coerceIn(0, (meta.pageCount - 1).coerceAtLeast(0))
        val savedStrokes = PdfLiteEngine.loadStrokes(context, pdfPath)
        pageCount = meta.pageCount
        pageRatios = meta.pageRatios
        activePageIdx = savedPage
        strokes = savedStrokes
        metaLoaded = true

        readerViewRef?.apply {
            resetForDocument(pdfPath, savedPage)
            this.pageCount = meta.pageCount
            this.pageRatios = meta.pageRatios
            setStrokes(savedStrokes)
            notifyMetaReady()
        }

        PdfLiteEngine.saveRecent(context, pdfTitle, pdfPath, meta.pageCount)

        // Render initial page immediately
        if (meta.pageCount > 0) {
            PdfLiteEngine.renderPageBitmap(context, pdfPath, savedPage)
            renderEpoch++
        }

        // Security inspection
        launch {
            val rep = PdfLiteEngine.inspectPdfSecurity(pdfPath)
            securityReport = rep
            if (rep.warnings.isNotEmpty()) {
                showSecurityBanner = true
                delay(4500L)
                showSecurityBanner = false
            }
        }

        // Background WebP optimization (skips already-cached docs automatically)
        launch {
            PdfLiteEngine.optimizePdfInBackground(context, pdfPath, savedPage) { done, total ->
                optProgress = if (done < total) Pair(done, total) else null
            }
        }
    }

    // Tight sliding window render (activePageIdx - 2 .. activePageIdx + 3 = 6 pages)
    LaunchedEffect(activePageIdx, metaLoaded, pdfPath) {
        if (!metaLoaded || pageCount <= 0) return@LaunchedEffect
        val start = (activePageIdx - 2).coerceAtLeast(0)
        val end = (activePageIdx + 3).coerceAtMost(pageCount - 1)
        val order = (start..end).sortedBy { kotlin.math.abs(it - activePageIdx) }
        for (p in order) {
            if (PdfLiteEngine.getCachedPageBitmap(pdfPath, p) == null) {
                PdfLiteEngine.renderPageBitmap(context, pdfPath, p)
                renderEpoch++
            }
        }
    }

    // Debounced lightweight last-page save (400ms; zero recents JSON rewrite!)
    LaunchedEffect(activePageIdx, metaLoaded, pdfPath) {
        if (!metaLoaded) return@LaunchedEffect
        delay(400L)
        PdfLiteEngine.saveLastPage(context, pdfPath, activePageIdx)
    }

    // Auto-hide fast scrollbar after 1.4s idle
    LaunchedEffect(scrollTick) {
        if (scrollTick > 0) {
            scrollbarVisible = true
            delay(1400L)
            scrollbarVisible = false
        }
    }

    // Debounced native API 35 In-PDF Search (automatically cancels old search on fast typing!)
    LaunchedEffect(pdfPath, searchQuery, searchOpen) {
        if (!searchOpen) return@LaunchedEffect
        val q = searchQuery.trim()
        if (q.length < 2) {
            searchHits = emptyList()
            searchIdx = 0
            isSearching = false
            readerViewRef?.clearHighlight()
            return@LaunchedEffect
        }
        delay(300L)
        isSearching = true
        val hits = PdfLiteEngine.searchPdfContent(pdfPath, q)
        isSearching = false
        searchHits = hits
        searchIdx = 0
        if (hits.isNotEmpty()) {
            val first = hits[0]
            readerViewRef?.jumpToPage(first.pageIndex, first.matchRectNorm)
        } else {
            readerViewRef?.clearHighlight()
        }
    }

    // Helper: open Page Text / OCR / TTS / VLM sheet
    fun openPageTextOcrSheet(forceOcr: Boolean = false) {
        showTextOcrSheet = true
        pageTextLoading = true
        pageTextResult = null
        scope.launch {
            pageTextResult = PdfLiteEngine.extractPageTextAndBlocks(context, pdfPath, activePageIdx, forceOcr)
            pageTextLoading = false
        }
    }

    // Helper: 1-tap VLM / AI Page Analysis (shares high-res PNG + OCR text prompt to Gemini / any VLM app)
    fun shareCurrentPageToVlm() {
        if (isExportingVlm) return
        isExportingVlm = true
        scope.launch {
            val res = PdfLiteEngine.exportPageForVlm(context, pdfPath, activePageIdx)
            isExportingVlm = false
            if (res == null) {
                Toast.makeText(context, "Sayfa görseli hazırlanamadı", Toast.LENGTH_SHORT).show()
                return@launch
            }
            val promptText = buildString {
                append("Bu PDF sayfasındaki ($pdfTitle - Sayfa ${activePageIdx + 1}) şema, diyagram, tablo, formül ve metinleri görsel olarak (VLM) analiz et, yapılandırılmış şekilde açıkla.")
                if (res.extractedText.isNotBlank()) {
                    append("\n\nÇıkarılan Metin (${res.textSource}):\n")
                    append(res.extractedText.take(2500))
                }
            }
            // Copy prompt to clipboard so even apps ignoring EXTRA_TEXT with images get it cleanly
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            cm?.setPrimaryClip(ClipData.newPlainText("VLM Analiz İstemi", promptText))

            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, res.imageUri)
                putExtra(Intent.EXTRA_TEXT, promptText)
                putExtra(Intent.EXTRA_SUBJECT, "$pdfTitle - Sayfa ${activePageIdx + 1}")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(shareIntent, "VLM / Yapay Zeka ile Analiz Et"))
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // 120Hz Hardware-Accelerated PDF Canvas
        AndroidView(
            factory = { ctx ->
                PdfReaderView(ctx).apply {
                    readerViewRef = this
                    this.pdfPath = pdfPath
                    this.pageCount = pageCount
                    this.pageRatios = pageRatios
                    this.darkInvert = darkInvert
                    this.singlePageMode = singlePageMode
                    this.drawEnabled = drawEnabled
                    this.isHighlighter = isHighlighter
                    this.isEraser = isEraser
                    this.penColor = penColor
                    this.penWidthNorm = if (isHighlighter) 0.028f else 0.006f
                    setStrokes(strokes)

                    onPageChanged = { idx -> activePageIdx = idx }
                    onZoomChanged = { z -> zoomLevel = z }
                    onToggleChrome = { chromeVisible = !chromeVisible }
                    onScrollActive = { scrollTick++ }
                    onStrokeAdded = { st ->
                        val updated = strokes + st
                        strokes = updated
                        setStrokes(updated)
                        scope.launch { PdfLiteEngine.saveStrokes(context, pdfPath, updated) }
                    }
                    onStrokeErased = { idx ->
                        if (idx in strokes.indices) {
                            val updated = strokes.toMutableList().apply { removeAt(idx) }
                            strokes = updated
                            setStrokes(updated)
                            scope.launch { PdfLiteEngine.saveStrokes(context, pdfPath, updated) }
                        }
                    }
                }
            },
            update = { v ->
                readerViewRef = v
                v.pageCount = pageCount
                v.pageRatios = pageRatios
                v.darkInvert = darkInvert
                v.singlePageMode = singlePageMode
                v.drawEnabled = drawEnabled
                v.isHighlighter = isHighlighter
                v.isEraser = isEraser
                v.penColor = penColor
                v.penWidthNorm = if (isHighlighter) 0.028f else 0.006f
                v.setStrokes(strokes)
                // Trigger redraw when new page bitmap finishes decoding
                if (renderEpoch >= 0) v.invalidate()
            },
            modifier = Modifier.fillMaxSize()
        )

        // Auto-hiding Fast Scrollbar on Right Edge
        if (pageCount > 1 && !drawEnabled) {
            androidx.compose.animation.AnimatedVisibility(
                visible = scrollbarVisible,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .fillMaxHeight(0.68f)
                    .width(28.dp)
                    .padding(end = 4.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .onSizeChanged { trackHeightPx = it.height.toFloat().coerceAtLeast(1f) }
                        .pointerInput(pageCount) {
                            detectDragGestures(
                                onDragStart = {
                                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                    scrollTick++
                                },
                                onDrag = { change, _ ->
                                    change.consume()
                                    val frac = (change.position.y / trackHeightPx).coerceIn(0f, 1f)
                                    readerViewRef?.scrollToFraction(frac)
                                    scrollTick++
                                }
                            )
                        },
                    contentAlignment = Alignment.TopCenter
                ) {
                    val frac = if (pageCount > 1) activePageIdx.toFloat() / (pageCount - 1).toFloat() else 0f
                    val thumbTopFrac = (frac * 0.86f).coerceIn(0f, 0.86f)
                    Column(modifier = Modifier.fillMaxSize()) {
                        if (thumbTopFrac > 0f) Spacer(Modifier.weight(thumbTopFrac))
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
                            modifier = Modifier
                                .width(6.dp)
                                .height(46.dp)
                                .align(Alignment.CenterHorizontally)
                        ) {}
                        val rem = (0.86f - thumbTopFrac).coerceAtLeast(0.001f)
                        Spacer(Modifier.weight(rem))
                    }
                }
            }
        }

        // Top Overlay Bar (Smooth slide/fade on tap)
        androidx.compose.animation.AnimatedVisibility(
            visible = chromeVisible || searchOpen,
            enter = slideInVertically(initialOffsetY = { -it }) + fadeIn(),
            exit = slideOutVertically(targetOffsetY = { -it }) + fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.94f))
                    .statusBarsPadding()
            ) {
                if (searchOpen) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = {
                            ocrSearchJob?.cancel()
                            searchOpen = false
                            searchQuery = ""
                            searchHits = emptyList()
                            isOcrSearching = false
                            readerViewRef?.clearHighlight()
                        }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Kapat")
                        }
                        Box(modifier = Modifier.weight(1f)) {
                            if (searchQuery.isEmpty()) {
                                Text(
                                    "PDF içinde ara...",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontSize = 15.sp
                                )
                            }
                            BasicTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                singleLine = true,
                                textStyle = TextStyle(color = MaterialTheme.colorScheme.onSurface, fontSize = 15.sp),
                                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        when {
                            isSearching -> CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            isOcrSearching -> Text(ocrSearchProgress, fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
                            searchHits.isNotEmpty() -> {
                                Text("${searchIdx + 1}/${searchHits.size}", fontSize = 12.sp)
                                IconButton(onClick = {
                                    searchIdx = (searchIdx - 1 + searchHits.size) % searchHits.size
                                    val hit = searchHits[searchIdx]
                                    readerViewRef?.jumpToPage(hit.pageIndex, hit.matchRectNorm)
                                }) { Icon(Icons.Default.KeyboardArrowUp, contentDescription = "Önceki") }
                                IconButton(onClick = {
                                    searchIdx = (searchIdx + 1) % searchHits.size
                                    val hit = searchHits[searchIdx]
                                    readerViewRef?.jumpToPage(hit.pageIndex, hit.matchRectNorm)
                                }) { Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Sonraki") }
                            }
                            searchQuery.trim().length >= 2 -> {
                                // 1-tap Offline ML Kit OCR Search fallback for scanned PDFs!
                                TextButton(onClick = {
                                    ocrSearchJob?.cancel()
                                    isOcrSearching = true
                                    ocrSearchProgress = "OCR..."
                                    ocrSearchJob = scope.launch {
                                        val hits = PdfLiteEngine.searchPdfWithOcr(context, pdfPath, searchQuery) { d, t ->
                                            ocrSearchProgress = "OCR $d/$t"
                                        }
                                        isOcrSearching = false
                                        searchHits = hits
                                        searchIdx = 0
                                        if (hits.isNotEmpty()) {
                                            readerViewRef?.jumpToPage(hits[0].pageIndex, hits[0].matchRectNorm)
                                        } else {
                                            Toast.makeText(context, "OCR aramasında sonuç bulunamadı", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                }) {
                                    Text("OCR Tara", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = {
                            if (metaLoaded) PdfLiteEngine.saveLastPage(context, pdfPath, activePageIdx)
                            onBackToHome()
                        }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Geri")
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                pdfTitle,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                fontSize = 15.sp
                            )
                            optProgress?.let { (d, t) ->
                                Text(
                                    "Hızlandırılıyor $d/$t",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                        if (zoomLevel > 1.15f) {
                            TextButton(onClick = { readerViewRef?.resetZoom() }) {
                                Text("${(zoomLevel * 100).toInt()}%", fontSize = 12.sp)
                            }
                        }
                        IconButton(onClick = { searchOpen = true }) {
                            Icon(Icons.Default.Search, contentDescription = "PDF İçi Ara")
                        }
                        Box {
                            IconButton(onClick = { showOverflowMenu = true }) {
                                Icon(Icons.Default.MoreVert, contentDescription = "Menü")
                            }
                            DropdownMenu(
                                expanded = showOverflowMenu,
                                onDismissRequest = { showOverflowMenu = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text(if (drawEnabled) "İşaretlemeyi Kapat (Salt Okuma)" else "İşaretleme Modu (Parmak / Kalem)") },
                                    leadingIcon = { Icon(Icons.Default.BorderColor, contentDescription = null) },
                                    onClick = { drawEnabled = !drawEnabled; showOverflowMenu = false }
                                )
                                DropdownMenuItem(
                                    text = { Text("Metin, OCR & VLM (Şema/Tablo)") },
                                    leadingIcon = { Icon(Icons.Default.DocumentScanner, contentDescription = null) },
                                    onClick = { showOverflowMenu = false; openPageTextOcrSheet(forceOcr = false) }
                                )
                                DropdownMenuItem(
                                    text = { Text("VLM ile Görsel/Şema Analiz Et") },
                                    leadingIcon = { Icon(Icons.Default.AutoAwesome, contentDescription = null) },
                                    onClick = { showOverflowMenu = false; shareCurrentPageToVlm() }
                                )
                                HorizontalDivider()
                                DropdownMenuItem(
                                    text = { Text(if (singlePageMode) "Sürekli Dikey Kaydırma" else "Tek Sayfa (Yana Kaydır)") },
                                    leadingIcon = { Icon(if (singlePageMode) Icons.Default.ViewAgenda else Icons.Default.ViewCarousel, contentDescription = null) },
                                    onClick = { singlePageMode = !singlePageMode; showOverflowMenu = false }
                                )
                                DropdownMenuItem(
                                    text = { Text(if (keepScreenOn) "✓ Ekranı Açık Tut" else "Ekranı Açık Tut") },
                                    onClick = { keepScreenOn = !keepScreenOn; showOverflowMenu = false }
                                )
                                DropdownMenuItem(
                                    text = { Text("Sayfaya Git") },
                                    onClick = { showJumpDialog = true; showOverflowMenu = false }
                                )
                                DropdownMenuItem(
                                    text = { Text("PDF Böl") },
                                    leadingIcon = { Icon(Icons.Default.ContentCut, contentDescription = null) },
                                    onClick = { showSplitDialog = true; showOverflowMenu = false }
                                )
                                DropdownMenuItem(
                                    text = { Text("PDF Sıkıştır (Ultra)") },
                                    leadingIcon = { Icon(Icons.Default.Compress, contentDescription = null) },
                                    onClick = { showCompressDialog = true; showOverflowMenu = false }
                                )
                                DropdownMenuItem(
                                    text = { Text("Yazdır") },
                                    leadingIcon = { Icon(Icons.Default.Print, contentDescription = null) },
                                    onClick = { showOverflowMenu = false; PdfLiteEngine.printPdf(context, pdfPath, pdfTitle) }
                                )
                                DropdownMenuItem(
                                    text = { Text("Paylaş") },
                                    leadingIcon = { Icon(Icons.Default.Share, contentDescription = null) },
                                    onClick = { showOverflowMenu = false; PdfLiteEngine.sharePdf(context, pdfPath, pdfTitle) }
                                )
                                DropdownMenuItem(
                                    text = { Text("Güvenlik Raporu") },
                                    leadingIcon = { Icon(Icons.Default.Security, contentDescription = null) },
                                    onClick = { showSecurityDialog = true; showOverflowMenu = false }
                                )
                            }
                        }
                    }
                }

                // Auto-hiding Security Warning Banner
                androidx.compose.animation.AnimatedVisibility(visible = showSecurityBanner) {
                    val warnCount = securityReport?.warnings?.size ?: 0
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFFF59E0B).copy(alpha = 0.16f))
                            .clickable { showSecurityDialog = true; showSecurityBanner = false }
                            .padding(horizontal = 14.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Warning, contentDescription = null, tint = Color(0xFFD97706), modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "$warnCount güvenlik notu algılandı (Yalıtıldı • Detay için dokun)",
                            fontSize = 12.sp,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        // Bottom Bar: Balanced Read-Only Bar OR Finger/Stylus Highlighter Toolbar
        androidx.compose.animation.AnimatedVisibility(
            visible = chromeVisible || drawEnabled,
            enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
            exit = slideOutVertically(targetOffsetY = { it }) + fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Surface(
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.95f),
                tonalElevation = 4.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
            ) {
                if (!drawEnabled) {
                    // Balanced Read-Only bottom bar (Page Pill + Slim Progress + 3 Quick Ergonomic Actions)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.clickable { showJumpDialog = true }
                        ) {
                            Text(
                                text = if (pageCount > 0) "${activePageIdx + 1} / $pageCount" else "—",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        val frac = if (pageCount > 1) (activePageIdx + 1).toFloat() / pageCount.toFloat() else 1f
                        LinearProgressIndicator(
                            progress = { frac.coerceIn(0f, 1f) },
                            modifier = Modifier
                                .weight(1f)
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp))
                        )
                        Spacer(Modifier.width(6.dp))
                        IconButton(
                            onClick = {
                                view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                                isHighlighter = true
                                isEraser = false
                                penColor = 0x66FACC15
                                drawEnabled = true
                            },
                            modifier = Modifier.size(38.dp)
                        ) {
                            Icon(Icons.Default.BorderColor, contentDescription = "Parmakla Vurgula", modifier = Modifier.size(20.dp))
                        }
                        IconButton(
                            onClick = {
                                view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                                openPageTextOcrSheet(forceOcr = false)
                            },
                            modifier = Modifier.size(38.dp)
                        ) {
                            Icon(Icons.Default.DocumentScanner, contentDescription = "Metin, OCR & VLM", modifier = Modifier.size(20.dp))
                        }
                        IconButton(
                            onClick = {
                                view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                                darkInvert = !darkInvert
                            },
                            modifier = Modifier.size(38.dp)
                        ) {
                            Icon(
                                if (darkInvert) Icons.Default.LightMode else Icons.Default.DarkMode,
                                contentDescription = "Gece Modu",
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                } else {
                    // Finger & Stylus Highlighter / Pen / Eraser Bar
                    val hiColors = listOf(0x66FACC15, 0x664ADE80, 0x66F472B6, 0x6660A5FA)
                    val penColors = listOf(0xFFDC2626.toInt(), 0xFF2563EB.toInt(), 0xFF16A34A.toInt(), 0xFF111827.toInt())
                    val palette = if (isHighlighter) hiColors else penColors

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        TextButton(onClick = {
                            isHighlighter = true; isEraser = false; penColor = hiColors[0]
                        }) {
                            Text(
                                "Fosforlu",
                                fontWeight = if (isHighlighter && !isEraser) FontWeight.Bold else FontWeight.Normal,
                                fontSize = 12.sp
                            )
                        }
                        TextButton(onClick = {
                            isHighlighter = false; isEraser = false; penColor = penColors[0]
                        }) {
                            Text(
                                "Kalem",
                                fontWeight = if (!isHighlighter && !isEraser) FontWeight.Bold else FontWeight.Normal,
                                fontSize = 12.sp
                            )
                        }
                        TextButton(onClick = { isEraser = !isEraser }) {
                            Text(
                                "Silgi",
                                fontWeight = if (isEraser) FontWeight.Bold else FontWeight.Normal,
                                color = if (isEraser) Color(0xFFDC2626) else MaterialTheme.colorScheme.onSurface,
                                fontSize = 12.sp
                            )
                        }
                        for (c in palette) {
                            val selected = !isEraser && penColor == c
                            Box(
                                modifier = Modifier
                                    .size(24.dp)
                                    .clip(CircleShape)
                                    .background(Color(c))
                                    .border(
                                        width = if (selected) 2.5.dp else 1.dp,
                                        color = if (selected) MaterialTheme.colorScheme.onSurface else Color.Gray.copy(alpha = 0.4f),
                                        shape = CircleShape
                                    )
                                    .clickable { isEraser = false; penColor = c }
                            )
                        }
                        Spacer(Modifier.weight(1f))
                        IconButton(
                            enabled = strokes.isNotEmpty(),
                            onClick = {
                                if (strokes.isNotEmpty()) {
                                    val updated = strokes.dropLast(1)
                                    strokes = updated
                                    readerViewRef?.setStrokes(updated)
                                    scope.launch { PdfLiteEngine.saveStrokes(context, pdfPath, updated) }
                                }
                            },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "Geri Al", modifier = Modifier.size(18.dp))
                        }
                        IconButton(
                            onClick = { drawEnabled = false },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(Icons.Default.Check, contentDescription = "Bitti", tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
        }

        // VLM Export Progress Overlay
        if (isExportingVlm) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.4f)),
                contentAlignment = Alignment.Center
            ) {
                Surface(shape = RoundedCornerShape(18.dp), tonalElevation = 6.dp) {
                    Row(
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.5.dp)
                        Text("VLM için yüksek çözünürlüklü sayfa hazırlanıyor...", fontSize = 13.sp)
                    }
                }
            }
        }
    }

    // -------------------------------------------------------------------------
    // Page Text, Offline OCR, Read-Aloud (TTS), 1-Tap Block Highlight & VLM Sheet
    // -------------------------------------------------------------------------
    if (showTextOcrSheet) {
        ModalBottomSheet(
            onDismissRequest = {
                showTextOcrSheet = false
            },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp)
                    .padding(bottom = 24.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "Sayfa ${activePageIdx + 1} • Metin & OCR",
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp
                        )
                        val badge = when (pageTextResult?.source) {
                            "NATIVE" -> "Doğrudan PDF Metin Katmanı (Android 15)"
                            "OCR" -> "Çevrimdışı ML Kit OCR ile Tarandı"
                            else -> "Taranmış veya görsel ağırlıklı sayfa"
                        }
                        Text(badge, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    // Force OCR re-scan button for hybrid / VLM PDFs
                    TextButton(
                        enabled = !pageTextLoading,
                        onClick = { openPageTextOcrSheet(forceOcr = true) }
                    ) {
                        Text("OCR Yenile", fontSize = 12.sp)
                    }
                }

                Spacer(Modifier.height(10.dp))

                // Quick action row: Copy OCR/Native Text + VLM Visual/Diagram Analysis
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        enabled = !pageTextLoading && !pageTextResult?.fullText.isNullOrBlank(),
                        onClick = {
                            val txt = pageTextResult?.fullText ?: return@OutlinedButton
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cm?.setPrimaryClip(ClipData.newPlainText("PDF Metni", txt))
                            Toast.makeText(context, "Sayfa metni kopyalandı", Toast.LENGTH_SHORT).show()
                        },
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Metni Kopyala", fontSize = 12.sp)
                    }

                    Button(
                        onClick = {
                            showTextOcrSheet = false
                            shareCurrentPageToVlm()
                        },
                        modifier = Modifier.weight(1.25f),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("VLM Şema/Görsel Analiz", fontSize = 12.sp)
                    }
                }

                Spacer(Modifier.height(12.dp))
                HorizontalDivider()
                Spacer(Modifier.height(8.dp))

                if (pageTextLoading) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(160.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(modifier = Modifier.size(28.dp))
                            Spacer(Modifier.height(10.dp))
                            Text("Metin ve çevrimdışı OCR taranıyor...", fontSize = 13.sp)
                        }
                    }
                } else {
                    val res = pageTextResult
                    if (res == null || res.fullText.isBlank()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text("Bu sayfada düz metin bulunamadı (diyagram, el yazısı veya görsel olabilir).", fontSize = 13.sp)
                            Spacer(Modifier.height(10.dp))
                            Button(onClick = {
                                showTextOcrSheet = false
                                shareCurrentPageToVlm()
                            }) {
                                Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("VLM (Görsel Yapay Zeka) ile Analiz Et")
                            }
                        }
                    } else {
                        Text(
                            "Satıra dokunarak kalemsiz anında vurgulayabilir veya metni seçip kopyalayabilirsiniz:",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(6.dp))
                        SelectionContainer {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 320.dp)
                                    .verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (res.blocks.isNotEmpty()) {
                                    for (block in res.blocks) {
                                        Surface(
                                            shape = RoundedCornerShape(10.dp),
                                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    block.text,
                                                    fontSize = 13.sp,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                if (block.rectNorm != null) {
                                                    IconButton(
                                                        onClick = {
                                                            // 1-tap instant highlighter stroke over this OCR/native text line!
                                                            val r = block.rectNorm
                                                            val cy = r.centerY()
                                                            val hNorm = (r.height()).coerceIn(0.012f, 0.055f)
                                                            val st = LiteStroke(
                                                                pageIndex = activePageIdx,
                                                                isHighlighter = true,
                                                                colorInt = 0x66FACC15,
                                                                strokeWidthNorm = hNorm,
                                                                points = listOf(Pair(r.left, cy), Pair(r.right, cy))
                                                            )
                                                            val updated = strokes + st
                                                            strokes = updated
                                                            readerViewRef?.setStrokes(updated)
                                                            scope.launch { PdfLiteEngine.saveStrokes(context, pdfPath, updated) }
                                                            Toast.makeText(context, "Satır vurgulandı", Toast.LENGTH_SHORT).show()
                                                        },
                                                        modifier = Modifier.size(30.dp)
                                                    ) {
                                                        Icon(
                                                            Icons.Default.BorderColor,
                                                            contentDescription = "Satırı Vurgula",
                                                            tint = Color(0xFFEAB308),
                                                            modifier = Modifier.size(16.dp)
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                } else {
                                    Text(res.fullText, fontSize = 14.sp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Go-to-Page Dialog
    if (showJumpDialog) {
        var pageInput by remember { mutableStateOf("${activePageIdx + 1}") }
        val parsed = pageInput.toIntOrNull()
        val isValid = parsed != null && parsed in 1..pageCount
        AlertDialog(
            onDismissRequest = { showJumpDialog = false },
            title = { Text("Sayfaya Git (1 - $pageCount)") },
            text = {
                OutlinedTextField(
                    value = pageInput,
                    onValueChange = { pageInput = it.filter { ch -> ch.isDigit() } },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    isError = pageInput.isNotEmpty() && !isValid
                )
            },
            confirmButton = {
                TextButton(
                    enabled = isValid,
                    onClick = {
                        readerViewRef?.jumpToPage((parsed!! - 1).coerceIn(0, pageCount - 1))
                        showJumpDialog = false
                    }
                ) { Text("Git") }
            },
            dismissButton = {
                TextButton(onClick = { showJumpDialog = false }) { Text("İptal") }
            }
        )
    }

    // Split PDF Dialog with inline validation + progress
    if (showSplitDialog) {
        var startStr by remember { mutableStateOf("${activePageIdx + 1}") }
        var endStr by remember { mutableStateOf("${pageCount.coerceAtLeast(1)}") }
        var outName by remember { mutableStateOf("${pdfTitle}_bolunmus") }
        var splitting by remember { mutableStateOf(false) }
        var splitDone by remember { mutableIntStateOf(0) }
        var splitTotal by remember { mutableIntStateOf(0) }

        val sVal = startStr.toIntOrNull()
        val eVal = endStr.toIntOrNull()
        val validationError = when {
            sVal == null || eVal == null -> "Başlangıç ve bitiş sayfası girin"
            sVal < 1 || eVal > pageCount -> "Aralık 1 ile $pageCount arasında olmalıdır"
            sVal > eVal -> "Başlangıç sayfası bitişten büyük olamaz"
            else -> null
        }

        AlertDialog(
            onDismissRequest = { if (!splitting) showSplitDialog = false },
            title = { Text("PDF Böl") },
            text = {
                Column {
                    OutlinedTextField(
                        value = outName,
                        onValueChange = { outName = it },
                        singleLine = true,
                        label = { Text("Dosya Adı") },
                        enabled = !splitting
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = startStr,
                            onValueChange = { startStr = it.filter { c -> c.isDigit() } },
                            singleLine = true,
                            label = { Text("Başlangıç") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            enabled = !splitting,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = endStr,
                            onValueChange = { endStr = it.filter { c -> c.isDigit() } },
                            singleLine = true,
                            label = { Text("Bitiş") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            enabled = !splitting,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    if (validationError != null) {
                        Spacer(Modifier.height(6.dp))
                        Text(validationError, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                    }
                    if (splitting) {
                        Spacer(Modifier.height(10.dp))
                        Text("Bölünüyor: $splitDone / $splitTotal sayfa", fontSize = 12.sp)
                        LinearProgressIndicator(
                            progress = { if (splitTotal > 0) splitDone.toFloat() / splitTotal else 0f },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !splitting && validationError == null,
                    onClick = {
                        splitting = true
                        scope.launch {
                            val uri = PdfLiteEngine.splitPdfPages(
                                context, pdfPath, sVal!!, eVal!!, outName
                            ) { d, t ->
                                splitDone = d
                                splitTotal = t
                            }
                            splitting = false
                            showSplitDialog = false
                            Toast.makeText(
                                context,
                                if (uri != null) "İndirilenler klasörüne kaydedildi" else "PDF bölme başarısız",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    }
                ) { Text("Kaydet") }
            },
            dismissButton = {
                TextButton(enabled = !splitting, onClick = { showSplitDialog = false }) { Text("İptal") }
            }
        )
    }

    if (showCompressDialog) {
        CompressPdfDialog(
            pdfPath = pdfPath,
            pdfTitle = pdfTitle,
            onDismiss = { showCompressDialog = false }
        )
    }

    // Security Report Dialog
    if (showSecurityDialog) {
        val rep = securityReport
        AlertDialog(
            onDismissRequest = { showSecurityDialog = false },
            title = { Text("Güvenlik Raporu") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "Uygulama tamamen çevrimdışıdır (sıfır INTERNET izni). JavaScript, form gönderimi ve otomatik tetikleyiciler asla çalıştırılmaz.",
                        fontSize = 13.sp
                    )
                    HorizontalDivider()
                    if (rep == null) {
                        Text("Tarama devam ediyor...")
                    } else {
                        Text(
                            String.format(Locale.forLanguageTag("tr-TR"), "Boyut: %.2f MB • Başlık: %s", rep.fileSizeMb, if (rep.headerValid) "Geçerli (%PDF)" else "Uyarı"),
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp
                        )
                        if (rep.warnings.isEmpty()) {
                            Text("✓ Riskli betik veya harici tetikleyici bulunmadı.", color = Color(0xFF16A34A), fontSize = 13.sp)
                        } else {
                            for (w in rep.warnings) {
                                Text("• $w", fontSize = 12.sp)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSecurityDialog = false }) { Text("Tamam") }
            }
        )
    }
}

@Composable
private fun CompressPdfDialog(
    pdfPath: String,
    pdfTitle: String,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var selectedLevel by remember { mutableStateOf(CompressLevel.BALANCED) }
    var outName by remember { mutableStateOf("${pdfTitle}_sikistirilmis") }
    var running by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf("") }
    var progress by remember { mutableFloatStateOf(0f) }
    var result by remember { mutableStateOf<CompressResult?>(null) }

    AlertDialog(
        onDismissRequest = { if (!running) onDismiss() },
        title = { Text("PDF Sıkıştır (Ultra Hibrit)") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (result != null) {
                    val r = result!!
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = Color(0xFF16A34A).copy(alpha = 0.14f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                "${PdfLiteEngine.formatSize(r.originalBytes)}  →  ${PdfLiteEngine.formatSize(r.compressedBytes)}",
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp,
                                color = Color(0xFF16A34A)
                            )
                            Text(
                                "%${r.savedPercent} küçüldü • İndirilenler klasörüne kaydedildi",
                                fontSize = 13.sp
                            )
                            Text(
                                if (r.usedMuPdfEngine) "Motor: PDFBox Görsel + MuPDF C (Object Streams)"
                                else "Motor: PDFBox Görsel Optimizasyon",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    Text(
                        "Metin, vektör ve OCR katmanına dokunmadan gömülü görselleri, tekrarları ve PDF nesne akışlarını 2 aşamalı (PDFBox + MuPDF C) sıkıştırır.",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = outName,
                        onValueChange = { outName = it },
                        singleLine = true,
                        label = { Text("Çıktı Dosya Adı") },
                        enabled = !running,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (lvl in CompressLevel.entries) {
                            FilterChip(
                                selected = selectedLevel == lvl,
                                onClick = { if (!running) selectedLevel = lvl },
                                label = { Text(lvl.label) },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                    if (running) {
                        Text(statusText, fontSize = 12.sp)
                        LinearProgressIndicator(
                            progress = { progress.coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        },
        confirmButton = {
            if (result != null) {
                TextButton(onClick = onDismiss) { Text("Tamam") }
            } else {
                TextButton(
                    enabled = !running && outName.isNotBlank(),
                    onClick = {
                        running = true
                        statusText = "Başlatılıyor..."
                        progress = 0.02f
                        scope.launch {
                            val res = PdfLiteEngine.compressPdfUltra(
                                context = context,
                                pdfPath = pdfPath,
                                level = selectedLevel,
                                outputName = outName
                            ) { st, pr ->
                                statusText = st
                                progress = pr
                            }
                            running = false
                            if (res != null) {
                                result = res
                            } else {
                                Toast.makeText(context, "Sıkıştırma başarısız oldu", Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                ) { Text("Sıkıştır") }
            }
        },
        dismissButton = {
            if (result == null) {
                TextButton(enabled = !running, onClick = onDismiss) { Text("İptal") }
            }
        }
    )
}
