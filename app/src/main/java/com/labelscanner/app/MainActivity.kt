package com.labelscanner.app

import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.lazy.LazyRow
import kotlinx.coroutines.*
import android.graphics.Matrix
import android.media.ExifInterface

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
        setContent {
            Appearance()
        }
    }
}

private data class WeekDayItem(
    val dateKey: String,
    val dayShort: String,
    val dayDate: String
)

private fun buildWorkWeek(weekOffset: Int): List<WeekDayItem> {
    val cal = Calendar.getInstance()
    cal.firstDayOfWeek = Calendar.MONDAY
    val dow = cal.get(Calendar.DAY_OF_WEEK)
    val diffFromMonday = if (dow == Calendar.SUNDAY) -6 else Calendar.MONDAY - dow
    cal.add(Calendar.DAY_OF_MONTH, diffFromMonday + weekOffset * 7)

    val dayNames = listOf("Пн", "Вт", "Ср", "Чт", "Пт", "Сб", "Нд")
    val keyFmt = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
    val dispFmt = SimpleDateFormat("dd.MM", Locale.getDefault())

    return (0..6).map { idx ->
        val item = WeekDayItem(
            dateKey = keyFmt.format(cal.time),
            dayShort = dayNames[idx],
            dayDate = dispFmt.format(cal.time)
        )
        cal.add(Calendar.DAY_OF_MONTH, 1)
        item
    }
}

private fun currentTimestamp(): String =
    SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault()).format(Date())


private fun newPhoto(context: Context) = File.createTempFile("defect_", ".jpg",
    File(context.filesDir, "defect_photos").apply { mkdirs() })

private fun photoBounds(path: String) = BitmapFactory.Options().apply {
    inJustDecodeBounds = true
    BitmapFactory.decodeFile(path, this)
}

fun copyPhoto(context: Context, uri: Uri): String? {
    val file = newPhoto(context)
    return try {
        requireNotNull(context.contentResolver.openInputStream(uri)).use { input ->
            file.outputStream().use { input.copyTo(it) }
        }
        require(photoBounds(file.path).outWidth > 0)
        file.path
    } catch (_: Exception) {
        file.delete()
        null
    }
}

@Composable
fun photoBitmap(path: String, limit: Int): Bitmap? {
    return produceState<Bitmap?>(null, path, limit) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val opts = photoBounds(path)
                opts.inJustDecodeBounds = false
                while (maxOf(opts.outWidth, opts.outHeight) / opts.inSampleSize.coerceAtLeast(1) > limit)
                    opts.inSampleSize = opts.inSampleSize.coerceAtLeast(1) * 2
                val bmp = requireNotNull(BitmapFactory.decodeFile(path, opts))
                val orientation = runCatching {
                    ExifInterface(path).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)
                }.getOrDefault(1)
                val matrix = Matrix()
                when (orientation) {
                    3, 4 -> matrix.setRotate(180f)
                    5, 6 -> matrix.setRotate(90f)
                    7, 8 -> matrix.setRotate(-90f)
                }
                if (orientation in listOf(2,4,5,7)) matrix.postScale(-1f,1f)
                Bitmap.createBitmap(bmp,0,0,bmp.width,bmp.height,matrix,true)
            }.getOrNull()
        }
    }.value
}

private data class PhotoView(val paths: List<String>, val code: String, val index: Int)

private fun savePhotoToGallery(context: Context, sourcePath: String, mainCode: String = ""): String? {
    val srcFile = File(sourcePath)
    if (!srcFile.exists()) return null

    val safeCode = mainCode.replace(Regex("[^a-zA-Z0-9_-]"), "_").ifBlank { "order" }
    val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
    val fileName = "brak_${safeCode}_$stamp.jpg"

    return try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/LabelScanner")
            }
            val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: return null
            context.contentResolver.openOutputStream(uri)?.use { out ->
                FileInputStream(srcFile).use { input ->
                    input.copyTo(out)
                }
            }
            "Pictures/LabelScanner/$fileName"
        } else {
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                "LabelScanner"
            )
            if (!dir.exists()) dir.mkdirs()
            val dest = File(dir, fileName)
            FileInputStream(srcFile).use { input ->
                FileOutputStream(dest).use { out ->
                    input.copyTo(out)
                }
            }
            dest.absolutePath
        }
    } catch (_: Exception) {
        null
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LabelScannerApp(openAbout: () -> Unit, openStyle: () -> Unit, snow: Int, accent: Color) {
    val context = LocalContext.current

    val tabs = remember {
        mutableStateListOf<LabelTab>().apply {
            addAll(StorageManager.loadTabs(context))
        }
    }

    fun persist() {
        StorageManager.saveTabs(context, tabs.toList())
    }

    var selectedTabIndex by rememberSaveable { mutableIntStateOf(0) }
    val safeIndex = selectedTabIndex.coerceIn(0, (tabs.size - 1).coerceAtLeast(0))
    val activeTab = tabs[safeIndex]

    var weekOffset by rememberSaveable { mutableIntStateOf(0) }
    val weekDays = remember(weekOffset) { buildWorkWeek(weekOffset) }
    var selectedDateKey by rememberSaveable { mutableStateOf(StorageManager.todayKey()) }

    val visibleRows = remember(activeTab.rows, selectedDateKey) {
        activeTab.rows.filter { it.dateKey == selectedDateKey }
    }

    var showCamera by remember { mutableStateOf(false) }
    var editingRow by rememberSaveable { mutableStateOf<LabelRow?>(null) }
    var fullScreenPhoto by remember { mutableStateOf<PhotoView?>(null) }
    var showAddTabDialog by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
        if (granted) showCamera = true
        else Toast.makeText(context, "Потрібен дозвіл на камеру", Toast.LENGTH_SHORT).show()
    }

    // Вибір фото наклейки з галереї для розпізнавання коду
    val galleryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            try {
                val inputImage = InputImage.fromFilePath(context, uri)
                val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
                recognizer.process(inputImage)
                    .addOnSuccessListener { visionText ->
                        val parsed = LabelParser.parse(visionText.text)
                        val newRow = LabelRow(
                            mainCode = parsed.mainCode,
                            secondCode = if (activeTab.mode == ScanMode.CUTTING) parsed.secondCode else "",
                            partNumber = parsed.partNumber,
                            status = OrderStatus.NORMAL,
                            dateKey = selectedDateKey
                        )
                        editingRow = newRow
                    }
                    .addOnFailureListener {
                        Toast.makeText(context, "Не вдалося розпізнати текст на фото", Toast.LENGTH_SHORT).show()
                    }
            } catch (_: Exception) {
                Toast.makeText(context, "Помилка читання фото", Toast.LENGTH_SHORT).show()
            }
        }
    }

    Scaffold(
        containerColor = Color.Transparent, contentColor = MaterialTheme.colorScheme.onBackground,
        topBar = {
            TopAppBar(
                title = {
                    Column(Modifier.clickable(onClickLabel = "Про програму", onClick = openAbout)) {
                        Text(activeTab.title, maxLines = 1, fontSize = 18.sp, lineHeight = 21.sp)
                        Row(verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.background(accent.copy(alpha=.14f), RoundedCornerShape(16.dp))
                                .padding(horizontal=8.dp, vertical=3.dp)) {
                            Icon(Icons.Default.Info, null, Modifier.size(15.dp), tint=accent)
                            Spacer(Modifier.width(4.dp))
                            Text("Про програму", color=accent, fontSize=12.sp, lineHeight=16.sp, maxLines=1)
                        }
                    }
                },
                actions = {
                    IconButton(onClick = { showAddTabDialog = true }) {
                        Icon(Icons.Default.CreateNewFolder, contentDescription = "Нова вкладка")
                    }
                    IconButton(onClick = { showRenameDialog = true }) {
                        Icon(Icons.Default.Edit, contentDescription = "Перейменувати вкладку")
                    }
                    if (tabs.size > 1) {
                        IconButton(onClick = {
                            tabs.removeAt(safeIndex)
                            selectedTabIndex = (safeIndex - 1).coerceAtLeast(0)
                            persist()
                        }) {
                            Icon(Icons.Default.FolderDelete, contentDescription = "Видалити вкладку")
                        }
                    }
                    IconButton(onClick = {
                        val total = tabs.sumOf { it.rows.count { r -> r.dateKey == selectedDateKey } }
                        if (total == 0) {
                            Toast.makeText(context, "За обрану дату записів немає", Toast.LENGTH_SHORT).show()
                        } else {
                            val path = PdfExporter.exportAllTabsToPdf(context, tabs.toList(), selectedDateKey)
                            val msg = if (path != null) "Збережено PDF: $path" else "Помилка експорту PDF"
                            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                        }
                    }) {
                        Icon(Icons.Default.PictureAsPdf, contentDescription = "Експорт в PDF")
                    }
                }
            )
        },
        bottomBar = {
            if (!showCamera) {
                BottomAppBar(containerColor = MaterialTheme.colorScheme.surface, tonalElevation = 2.dp) {
                    Spacer(Modifier.width(8.dp))
                    OutlinedIconButton(onClick = { editingRow = LabelRow(dateKey = selectedDateKey) }) {
                        Icon(Icons.Default.Add, "Додати вручну")
                    }
                    OutlinedIconButton(onClick = { galleryLauncher.launch("image/*") }) {
                        Icon(Icons.Default.PhotoLibrary, "Код із галереї")
                    }
                    IconButton(onClick = openStyle) { Icon(Icons.Default.Palette, "Оформлення", tint = accent) }
                    Spacer(Modifier.weight(1f))
                    Button(onClick = {
                        if (hasCameraPermission) showCamera = true
                        else cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                    }) {
                        Icon(Icons.Default.QrCodeScanner, null)
                        Spacer(Modifier.width(8.dp))
                        Text("Сканувати")
                    }
                    Spacer(Modifier.width(12.dp))
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            if (showCamera) {
                CameraScannerView(
                    onResult = { parsed ->
                        showCamera = false
                        val row = LabelRow(
                            mainCode = parsed.mainCode,
                            secondCode = if (activeTab.mode == ScanMode.CUTTING) parsed.secondCode else "",
                            partNumber = parsed.partNumber,
                            status = OrderStatus.NORMAL,
                            dateKey = selectedDateKey
                        )
                        editingRow = row
                    },
                    onCancel = { showCamera = false }
                )
            } else {
                // Робочий тиждень (панель з датами зверху)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
                        .padding(horizontal = 4.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = { weekOffset -= 1 },
                        modifier = Modifier.size(30.dp)
                    ) {
                        Icon(Icons.Default.ChevronLeft, contentDescription = "Попередній тиждень")
                    }

                    Row(
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        weekDays.forEach { item ->
                            val isSelected = item.dateKey == selectedDateKey
                            val countForDay = activeTab.rows.count { it.dateKey == item.dateKey }
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(horizontal = 2.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(
                                        if (isSelected) MaterialTheme.colorScheme.primary
                                        else Color.Transparent
                                    )
                                    .clickable { selectedDateKey = item.dateKey }
                                    .padding(vertical = 5.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = item.dayShort,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = item.dayDate,
                                    fontSize = 10.sp,
                                    color = if (isSelected) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.9f) else Color.Gray
                                )
                                if (countForDay > 0) {
                                    Text(
                                        text = "$countForDay",
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }

                    IconButton(
                        onClick = { weekOffset += 1 },
                        modifier = Modifier.size(30.dp)
                    ) {
                        Icon(Icons.Default.ChevronRight, contentDescription = "Наступний тиждень")
                    }
                }

                ScrollableTabRow(
                    selectedTabIndex = safeIndex,
                    edgePadding = 8.dp
                ) {
                    tabs.forEachIndexed { index, tab ->
                        val dayCount = tab.rows.count { it.dateKey == selectedDateKey }
                        Tab(
                            selected = index == safeIndex,
                            onClick = { selectedTabIndex = index },
                            text = { Text("${tab.title} ($dayCount)") }
                        )
                    }
                }

                // Шапка таблиці
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        
                        .padding(horizontal = 6.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("№", Modifier.width(24.dp), fontWeight = FontWeight.Bold, fontSize = 11.sp)
                    Text("Основний код", Modifier.weight(1.1f), fontWeight = FontWeight.Bold, fontSize = 11.sp)
                    if (activeTab.mode == ScanMode.CUTTING) {
                        Text("Порізка", Modifier.weight(1.0f), fontWeight = FontWeight.Bold, fontSize = 11.sp)
                    }
                    Text("Деталь", Modifier.weight(0.75f), fontWeight = FontWeight.Bold, fontSize = 11.sp)
                    Text("Статус", Modifier.weight(0.85f), fontWeight = FontWeight.Bold, fontSize = 11.sp)
                    Spacer(Modifier.width(64.dp))
                }

                if (visibleRows.isEmpty()) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Default.QrCodeScanner, null, Modifier.size(44.dp), tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.height(12.dp))
                            Text("За $selectedDateKey записів немає", fontWeight = FontWeight.SemiBold)
                            Text("Відскануйте етикетку або натисніть +", fontSize = 13.sp)
                        }
                    }
                } else {
                    LazyColumn(modifier = Modifier.fillMaxSize()) {
                        itemsIndexed(visibleRows, key = { _, item -> item.id }) { index, row ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(MaterialTheme.colorScheme.surface.copy(alpha = if (index % 2 == 0) .88f else .74f))
                                    .padding(horizontal = 6.dp, vertical = 6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("${index + 1}", Modifier.width(24.dp), fontSize = 11.sp)
                                    Text(row.mainCode, Modifier.weight(1.1f), fontSize = 12.sp)
                                    if (activeTab.mode == ScanMode.CUTTING) {
                                        Text(row.secondCode, Modifier.weight(1.0f), fontSize = 12.sp)
                                    }
                                    Text(row.partNumber, Modifier.weight(0.75f), fontSize = 12.sp)

                                    Box(
                                        modifier = Modifier
                                            .weight(0.85f)
                                            .padding(end = 4.dp)
                                            .background(
                                                color = Color(row.status.colorHex).copy(alpha = 0.14f),
                                                shape = RoundedCornerShape(6.dp)
                                            )
                                            .border(
                                                width = 0.8.dp,
                                                color = accentForStatus(Color(row.status.colorHex)),
                                                shape = RoundedCornerShape(6.dp)
                                            )
                                            .clickable {
                                                val all = OrderStatus.entries
                                                val next = all[(all.indexOf(row.status) + 1) % all.size]
                                                val updated = row.copy(
                                                    status = next,
                                                    defectTime = if (next == OrderStatus.DEFECT) {
                                                        row.defectTime.ifBlank { currentTimestamp() }
                                                    } else ""
                                                )
                                                val updatedRows = activeTab.rows.toMutableList()
                                                val realIdx = updatedRows.indexOfFirst { it.id == row.id }
                                                if (realIdx >= 0) {
                                                    updatedRows[realIdx] = updated
                                                    tabs[safeIndex] = activeTab.copy(rows = updatedRows)
                                                    persist()
                                                }
                                                if (next == OrderStatus.DEFECT) {
                                                    editingRow = updated
                                                }
                                            }
                                            .padding(horizontal = 4.dp, vertical = 3.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = row.status.shortTitle,
                                            color = accentForStatus(Color(row.status.colorHex)),
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1
                                        )
                                    }

                                    IconButton(
                                        onClick = { editingRow = row },
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(Icons.Default.Edit, contentDescription = "Редагувати", modifier = Modifier.size(16.dp))
                                    }
                                    IconButton(
                                        onClick = {
                                            val updatedRows = activeTab.rows.filterNot { it.id == row.id }
                                            tabs[safeIndex] = activeTab.copy(rows = updatedRows)
                                            persist()
                                        },
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(Icons.Default.Delete, contentDescription = "Видалити", modifier = Modifier.size(16.dp))
                                    }
                                }

                                if (row.status == OrderStatus.DEFECT &&
                                    (row.defectNote.isNotBlank() || row.defectPhotos.isNotEmpty() || row.defectTime.isNotBlank())
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(start = 24.dp, top = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        if (row.defectPhotos.isNotEmpty()) {
                                            Icon(
                                                imageVector = Icons.Default.Image,
                                                contentDescription = "Відкрити фото браку",
                                                tint = Color(OrderStatus.DEFECT.colorHex),
                                                modifier = Modifier
                                                    .size(18.dp)
                                                    .clickable { fullScreenPhoto = PhotoView(row.defectPhotos, row.mainCode, 0) }
                                            )
                                        }
                                        val infoParts = mutableListOf<String>()
                                        if (row.defectPhotos.isNotEmpty()) infoParts.add("Фото: ${row.defectPhotos.size}")
                                        if (row.defectTime.isNotBlank()) infoParts.add(row.defectTime)
                                        if (row.defectNote.isNotBlank()) infoParts.add(row.defectNote)
                                        val desc = if (infoParts.isNotEmpty()) infoParts.joinToString(" • ") else "Фото браку"
                                        Text(
                                            text = desc,
                                            color = Color(OrderStatus.DEFECT.colorHex),
                                            fontSize = 11.sp,
                                            maxLines = 2
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (!showCamera && snow > 0) Snow(snow, accent)
    if (showAddTabDialog) {
        var newName by remember { mutableStateOf("") }
        var newMode by remember { mutableStateOf(ScanMode.EDGING) }

        AlertDialog(
            onDismissRequest = { showAddTabDialog = false },
            title = { Text("Нова вкладка") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        label = { Text("Назва вкладки") },
                        singleLine = true
                    )
                    Text("Тип таблиці:", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    ScanMode.entries.forEach { m ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { newMode = m }
                        ) {
                            RadioButton(selected = newMode == m, onClick = { newMode = m })
                            Text(m.label)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val title = newName.trim().ifEmpty { "Вкладка ${tabs.size + 1}" }
                    tabs.add(LabelTab(title = title, mode = newMode))
                    selectedTabIndex = tabs.lastIndex
                    persist()
                    showAddTabDialog = false
                }) { Text("Створити") }
            },
            dismissButton = {
                TextButton(onClick = { showAddTabDialog = false }) { Text("Скасувати") }
            }
        )
    }

    if (showRenameDialog) {
        var newTitle by remember(activeTab) { mutableStateOf(activeTab.title) }
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            title = { Text("Перейменувати вкладку") },
            text = {
                OutlinedTextField(
                    value = newTitle,
                    onValueChange = { newTitle = it },
                    singleLine = true,
                    label = { Text("Нова назва") }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (newTitle.isNotBlank()) {
                        tabs[safeIndex] = activeTab.copy(title = newTitle.trim())
                        persist()
                    }
                    showRenameDialog = false
                }) { Text("Зберегти") }
            },
            dismissButton = {
                TextButton(onClick = { showRenameDialog = false }) { Text("Скасувати") }
            }
        )
    }

    editingRow?.let { row ->
        var main by rememberSaveable(row.id) { mutableStateOf(row.mainCode) }
        var second by rememberSaveable(row.id) { mutableStateOf(row.secondCode) }
        var part by rememberSaveable(row.id) { mutableStateOf(row.partNumber) }
        var status by rememberSaveable(row.id) { mutableStateOf(row.status) }
        var defectNote by rememberSaveable(row.id) { mutableStateOf(row.defectNote) }
        var photos by rememberSaveable(row.id) { mutableStateOf(row.defectPhotos) }
        var defectTime by rememberSaveable(row.id) { mutableStateOf(row.defectTime) }
        var pending by rememberSaveable(row.id) { mutableStateOf<String?>(null) }
        var busy by remember { mutableStateOf(false) }
        val scope = rememberCoroutineScope()
        fun errorPhoto() = Toast.makeText(context, "Не вдалося додати фото", Toast.LENGTH_SHORT).show()
        val defectGalleryLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.GetMultipleContents()
        ) { uris ->
            busy = true
            scope.launch {
                val added = withContext(Dispatchers.IO) {
                    uris.mapNotNull { runCatching { copyPhoto(context, it) }.getOrNull() }
                }
                photos = photos + added
                if (added.size < uris.size) errorPhoto()
                busy = false
            }
        }
        val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
            pending?.let { path ->
                if (ok && photoBounds(path).outWidth > 0) photos = photos + path
                else {
                    File(path).delete()
                    if (ok) errorPhoto()
                }
            }
            pending = null
        }
        fun capture() {
            try {
                val file = newPhoto(context)
                pending = file.path
                camera.launch(androidx.core.content.FileProvider.getUriForFile(context, context.packageName + ".photos", file))
            } catch (_: Exception) {
                pending?.let { File(it).delete() }
                pending = null
                errorPhoto()
            }
        }
        val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
            hasCameraPermission = it
            if (it) capture() else Toast.makeText(context,"Потрібен доступ до камери",Toast.LENGTH_SHORT).show()
        }
        val match = remember(activeTab.rows, row.id, main) {
            activeTab.previousOrder(row.copy(mainCode = main))
        }
        var duplicate by remember { mutableStateOf<LabelRow?>(null) }
        fun saveRow(updatedRow: LabelRow) {
            val list = activeTab.rows.toMutableList()
            val idx = list.indexOfFirst { it.id == row.id }
            if (idx >= 0) list[idx] = updatedRow else list.add(updatedRow)
            tabs[safeIndex] = activeTab.copy(rows = list)
            persist()
            editingRow = null
        }
        fun discard() {
            (photos - row.defectPhotos.toSet()).forEach { File(it).delete() }
            editingRow = null
        }
        AlertDialog(
            onDismissRequest = { if (!busy) discard() },
            title = { Text("Дані запису") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    match?.let { prior ->
                        Surface(color = MaterialTheme.colorScheme.errorContainer, shape = RoundedCornerShape(16.dp)) {
                            Column(Modifier.fillMaxWidth().padding(12.dp)) {
                                Text("Замовлення вже є", fontWeight = FontWeight.Bold)
                                Text("${prior.mainCode} · ${prior.dateKey} · Деталь ${prior.partNumber.ifBlank { "—" }}")
                            }
                        }
                    }
                    OutlinedTextField(
                        value = main,
                        onValueChange = { main = it },
                        label = { Text("Основний код (напр. 81-2990528)") },
                        singleLine = true
                    )
                    if (activeTab.mode == ScanMode.CUTTING) {
                        OutlinedTextField(
                            value = second,
                            onValueChange = { second = it },
                            label = { Text("Код порізки (напр. 00-0422758)") },
                            singleLine = true
                        )
                    }
                    OutlinedTextField(
                        value = part,
                        onValueChange = { part = it },
                        label = { Text("№ деталі та копій (напр. 35 (1/1))") },
                        singleLine = true
                    )

                    Text("Статус замовлення:", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    OrderStatus.entries.forEach { s ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    status = s
                                    if (s == OrderStatus.DEFECT && defectTime.isBlank()) {
                                        defectTime = currentTimestamp()
                                    }
                                }
                        ) {
                            RadioButton(
                                selected = status == s,
                                onClick = {
                                    status = s
                                    if (s == OrderStatus.DEFECT && defectTime.isBlank()) {
                                        defectTime = currentTimestamp()
                                    }
                                }
                            )
                            Text(
                                text = s.title,
                                color = Color(s.colorHex),
                                fontWeight = if (status == s) FontWeight.Bold else FontWeight.Normal
                            )
                        }
                    }

                    if (status == OrderStatus.DEFECT) {
                        if (defectTime.isNotBlank()) {
                            Text(
                                text = "Час виявлення браку: $defectTime (не йде в PDF)",
                                fontSize = 12.sp,
                                color = Color(OrderStatus.DEFECT.colorHex),
                                fontWeight = FontWeight.Medium
                            )
                        }

                        OutlinedTextField(
                            value = defectNote,
                            onValueChange = { defectNote = it },
                            label = { Text("Опис дефекту (напр. скол, подряпина)") },
                            modifier = Modifier.fillMaxWidth(),
                            minLines = 2,
                            maxLines = 4
                        )

                        Text("Фото браку (натисни для повного екрану):", fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                enabled = !busy, onClick = { defectGalleryLauncher.launch("image/*") },
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                            ) {
                                Icon(Icons.Default.PhotoLibrary, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Галерея", fontSize = 12.sp)
                            }
                            OutlinedButton(
                                enabled = !busy, onClick = {
                                    if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) capture()
                                    else permission.launch(Manifest.permission.CAMERA)
                                },
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                            ) {
                                Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Камера", fontSize = 12.sp)
                            }
                        }


                        if (busy) LinearProgressIndicator()
                        if (photos.isNotEmpty()) {
                            Text("Фото: ${photos.size} · Гортайте вбік", fontSize = 12.sp)
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                itemsIndexed(photos, key = { _, path -> path }) { i, path ->
                                    Box(Modifier.size(168.dp,140.dp).background(Color.Black).clickable {
                                        fullScreenPhoto = PhotoView(photos,main,i)
                                    }) {
                                        photoBitmap(path,512)?.let {
                                            Image(it.asImageBitmap(),"Фото ${i+1}",Modifier.fillMaxSize(),contentScale=ContentScale.Fit)
                                        }
                                        IconButton(onClick = {
                                            photos = photos - path
                                            if (path !in row.defectPhotos) File(path).delete()
                                        }, modifier = Modifier.align(Alignment.TopEnd).background(Color.Black.copy(alpha=.6f))) {
                                            Icon(Icons.Default.Delete,"Видалити фото ${i+1}",tint=Color.White)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = !busy, onClick = {
                    val updatedRow = row.copy(
                        mainCode = main.trim(),
                        secondCode = if (activeTab.mode == ScanMode.CUTTING) second.trim() else "",
                        partNumber = part.trim(),
                        status = status,
                        defectNote = if (status == OrderStatus.DEFECT) defectNote.trim() else "",
                        defectPhotos = if (status == OrderStatus.DEFECT) photos else emptyList(),
                        defectTime = if (status == OrderStatus.DEFECT) defectTime.ifBlank { currentTimestamp() } else "",
                        dateKey = row.dateKey.ifBlank { selectedDateKey }
                    )
                    if (activeTab.previousOrder(updatedRow) != null) {
                        duplicate = updatedRow
                    } else saveRow(updatedRow)
                }) { Text("Зберегти") }
            },
            dismissButton = {
                TextButton(enabled = !busy, onClick = { discard() }) { Text("Скасувати") }
            }
        )
        duplicate?.let { candidate ->
            val previous = activeTab.previousOrder(candidate)
            AlertDialog(
                onDismissRequest = { duplicate = null },
                title = { Text("Замовлення вже є") },
                text = { Text("Код ${candidate.mainCode} уже є у вкладці «${activeTab.title}».\nДата: ${previous?.dateKey} · Деталь: ${previous?.partNumber.orEmpty().ifBlank { "—" }}\nЗберегти повтор?") },
                confirmButton = { TextButton(onClick = { saveRow(candidate) }) { Text("Зберегти повтор") } },
                dismissButton = { TextButton(onClick = { duplicate = null }) { Text("До редагування") } }
            )
        }
    }
    // Повноекранний перегляд фото браку з кнопкою витягування в галерею
    fullScreenPhoto?.let { view ->
        val photoPath = view.paths[view.index]
        val code = view.code
        val fullBitmap = key(photoPath) { photoBitmap(photoPath, 3072) }
        Dialog(
            onDismissRequest = { fullScreenPhoto = null },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black),
                contentAlignment = Alignment.Center
            ) {
                if (fullBitmap != null) {
                    Image(
                        bitmap = fullBitmap.asImageBitmap(),
                        contentDescription = "Повне фото браку",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    CircularProgressIndicator()
                }
                if (view.paths.size > 1) {
                    Row(Modifier.align(Alignment.BottomCenter).background(Color.Black.copy(alpha=.7f)),
                        verticalAlignment = Alignment.CenterVertically) {
                        IconButton(enabled=view.index>0,onClick={ fullScreenPhoto=view.copy(index=view.index-1) }) {
                            Icon(Icons.Default.ChevronLeft,"Попереднє",tint=Color.White)
                        }
                        Text("${view.index+1} / ${view.paths.size}",color=Color.White)
                        IconButton(enabled=view.index<view.paths.lastIndex,onClick={ fullScreenPhoto=view.copy(index=view.index+1) }) {
                            Icon(Icons.Default.ChevronRight,"Наступне",tint=Color.White)
                        }
                    }
                }
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    IconButton(
                        onClick = {
                            val saved = savePhotoToGallery(context, photoPath, code)
                            val msg = if (saved != null) "Фото збережено: $saved" else "Помилка збереження фото"
                            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                        },
                        modifier = Modifier.background(Color(0x99000000), RoundedCornerShape(20.dp))
                    ) {
                        Icon(Icons.Default.Download, contentDescription = "Витягнути фото в галерею", tint = Color.White)
                    }
                    IconButton(
                        onClick = { fullScreenPhoto = null },
                        modifier = Modifier.background(Color(0x99000000), RoundedCornerShape(20.dp))
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Закрити", tint = Color.White)
                    }
                }
            }
        }
    }

}

@Composable
fun CameraScannerView(
    onResult: (ParsedLabel) -> Unit,
    onCancel: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val executor = remember { Executors.newSingleThreadExecutor() }
    val imageCapture = remember {
        ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .build()
    }
    var processing by remember { mutableStateOf(false) }

    Box(modifier = Modifier.fillMaxSize()) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                val previewView = PreviewView(ctx)
                val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
                cameraProviderFuture.addListener({
                    val cameraProvider = cameraProviderFuture.get()
                    val preview = Preview.Builder().build().also {
                        it.setSurfaceProvider(previewView.surfaceProvider)
                    }
                    try {
                        cameraProvider.unbindAll()
                        cameraProvider.bindToLifecycle(
                            lifecycleOwner,
                            CameraSelector.DEFAULT_BACK_CAMERA,
                            preview,
                            imageCapture
                        )
                    } catch (_: Exception) {
                        Toast.makeText(ctx, "Не вдалося запустити камеру", Toast.LENGTH_SHORT).show()
                    }
                }, ContextCompat.getMainExecutor(ctx))
                previewView
            }
        )

        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(Color(0x99000000))
                .padding(20.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = onCancel, enabled = !processing) {
                Text("Скасувати", color = Color.White)
            }
            Button(
                enabled = !processing,
                onClick = {
                    processing = true
                    imageCapture.takePicture(
                        executor,
                        object : ImageCapture.OnImageCapturedCallback() {
                            @androidx.annotation.OptIn(ExperimentalGetImage::class)
                            override fun onCaptureSuccess(imageProxy: ImageProxy) {
                                val mediaImage = imageProxy.image
                                if (mediaImage != null) {
                                    val inputImage = InputImage.fromMediaImage(
                                        mediaImage,
                                        imageProxy.imageInfo.rotationDegrees
                                    )
                                    val recognizer = TextRecognition.getClient(
                                        TextRecognizerOptions.DEFAULT_OPTIONS
                                    )
                                    recognizer.process(inputImage)
                                        .addOnSuccessListener { visionText ->
                                            val parsed = LabelParser.parse(visionText.text)
                                            imageProxy.close()
                                            ContextCompat.getMainExecutor(context).execute {
                                                processing = false
                                                onResult(parsed)
                                            }
                                        }
                                        .addOnFailureListener {
                                            imageProxy.close()
                                            ContextCompat.getMainExecutor(context).execute {
                                                processing = false
                                                Toast.makeText(context, "Помилка розпізнавання", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                } else {
                                    imageProxy.close()
                                    processing = false
                                }
                            }

                            override fun onError(exception: ImageCaptureException) {
                                ContextCompat.getMainExecutor(context).execute {
                                    processing = false
                                    Toast.makeText(context, "Помилка зйомки", Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    )
                }
            ) {
                Text(if (processing) "Обробка..." else "Сфотографувати")
            }
        }
    }
}
