package com.example.autopartsstore

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.room.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

@Entity(tableName = "vin_records")
data class VinRecord(
    @PrimaryKey val vin: String,
    val carNote: String = "",
    val oilFilter: String = "",
    val airFilter: String = "",
    val cabinFilter: String = "",
    val fuelFilter: String = "",
    val sparkPlugs: String = "",
    val frontPads: String = "",
    val rearPads: String = "",
    val updatedAt: Long = System.currentTimeMillis()
)

@Dao
interface VinDao {
    @Query("SELECT * FROM vin_records WHERE vin = :vin LIMIT 1")
    fun observeVin(vin: String): Flow<VinRecord?>

    @Query("SELECT * FROM vin_records WHERE vin = :vin LIMIT 1")
    suspend fun getVin(vin: String): VinRecord?

    @Query("SELECT * FROM vin_records ORDER BY updatedAt DESC LIMIT 50")
    fun getAllVins(): Flow<List<VinRecord>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveVin(record: VinRecord)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VinMaintenanceDialog(
    vin: String,
    partDao: PartDao,
    vinDao: VinDao,
    onEditShelf: (PartEntity) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    val savedRecord by vinDao.observeVin(vin).collectAsState(initial = null)
    val record = savedRecord ?: VinRecord(vin = vin)

    var carNoteInput by remember(record.carNote) { mutableStateOf(record.carNote) }
    var expandedIndex by remember { mutableStateOf<Int?>(null) }
    var editingItemIndex by remember { mutableStateOf<Int?>(null) }
    var manualArticleInput by remember { mutableStateOf("") }
    var showAdeoBrowser by remember { mutableStateOf(false) }

    LaunchedEffect(vin) {
        if (vinDao.getVin(vin) == null) {
            vinDao.saveVin(VinRecord(vin = vin))
        }
    }

    val itemsList = listOf(
        Triple(0, "1. Фильтр масляный", record.oilFilter),
        Triple(1, "2. Фильтр воздушный", record.airFilter),
        Triple(2, "3. Фильтр салонный", record.cabinFilter),
        Triple(3, "4. Фильтр топливный", record.fuelFilter),
        Triple(4, "5. Свечи зажигания", record.sparkPlugs),
        Triple(5, "6. Колодки передние", record.frontPads),
        Triple(6, "7. Колодки задние", record.rearPads)
    )

    fun updateItemCode(index: Int, newCode: String) {
        val clean = newCode.trim()
        val updated = when (index) {
            0 -> record.copy(oilFilter = clean, updatedAt = System.currentTimeMillis())
            1 -> record.copy(airFilter = clean, updatedAt = System.currentTimeMillis())
            2 -> record.copy(cabinFilter = clean, updatedAt = System.currentTimeMillis())
            3 -> record.copy(fuelFilter = clean, updatedAt = System.currentTimeMillis())
            4 -> record.copy(sparkPlugs = clean, updatedAt = System.currentTimeMillis())
            5 -> record.copy(frontPads = clean, updatedAt = System.currentTimeMillis())
            6 -> record.copy(rearPads = clean, updatedAt = System.currentTimeMillis())
            else -> record
        }
        scope.launch { vinDao.saveVin(updated) }
    }

    if (showAdeoBrowser) {
        AdeoCatalogView(
            vin = vin,
            onAssignToItem = { idx, code ->
                updateItemCode(idx, code)
                expandedIndex = idx
                Toast.makeText(context, "Сохранено в пункт ${idx + 1}: $code", Toast.LENGTH_SHORT).show()
            },
            onClose = { showAdeoBrowser = false }
        )
        return
    }

    Surface(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            TopAppBar(
                title = { Text("ТО по VIN: $vin", fontSize = 15.sp, fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Назад")
                    }
                }
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = carNoteInput,
                        onValueChange = {
                            carNoteInput = it
                            scope.launch { vinDao.saveVin(record.copy(carNote = it)) }
                        },
                        placeholder = { Text("Авто / Госномер / Клиент...", fontSize = 13.sp) },
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = {
                            clipboard.setText(AnnotatedString(vin))
                            showAdeoBrowser = true
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1976D2)),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp)
                    ) {
                        Icon(Icons.Default.Language, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("adeopro.ru", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                }
                itemsList.forEach { (idx, title, savedCode) ->
                    val cleanCode = remember(savedCode) { normalizeCode(savedCode) }
                    val analogs by remember(cleanCode) {
                        if (cleanCode.length >= 3) partDao.findAnalogsSorted(cleanCode)
                        else kotlinx.coroutines.flow.flowOf(emptyList())
                    }.collectAsState(initial = emptyList())

                    val inStockCount = analogs.count { it.qty > 0 }
                    val isExpanded = expandedIndex == idx

                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = when {
                                inStockCount > 0 -> Color(0xFFE8F5E9)
                                savedCode.isNotEmpty() -> Color(0xFFFFF8E1)
                                else -> Color(0xFFF5F5F5)
                            }
                        )
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        if (savedCode.isEmpty()) {
                                            editingItemIndex = idx
                                            manualArticleInput = ""
                                        } else {
                                            expandedIndex = if (isExpanded) null else idx
                                        }
                                    }
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(title, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                    Text(
                                        text = if (savedCode.isNotEmpty()) "Артикул: $savedCode" else "Нажмите, чтобы задать артикул",
                                        fontSize = 12.sp,
                                        color = if (savedCode.isNotEmpty()) Color(0xFF1565C0) else Color.Gray
                                    )
                                }

                                if (savedCode.isNotEmpty()) {
                                    Text(
                                        text = if (inStockCount > 0) "Есть: $inStockCount" else "0 шт.",
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.sp,
                                        color = if (inStockCount > 0) Color(0xFF2E7D32) else Color(0xFFC62828),
                                        modifier = Modifier.padding(end = 6.dp)
                                    )
                                }

                                IconButton(
                                    onClick = {
                                        editingItemIndex = idx
                                        manualArticleInput = savedCode
                                    },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(Icons.Default.Edit, contentDescription = "Изменить", modifier = Modifier.size(16.dp))
                                }

                                Icon(
                                    imageVector = if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                    contentDescription = null
                                )
                            }

                            AnimatedVisibility(visible = isExpanded) {
                                Column(
                                    modifier = Modifier.padding(top = 6.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Divider()
                                    if (analogs.isEmpty()) {
                                        Text("В вашей базе совпадений не найдено", fontSize = 12.sp, color = Color.Gray)
                                    } else {
                                        analogs.forEach { part ->
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .background(
                                                        if (part.qty > 0) Color.White else Color(0xFFEEEEEE),
                                                        RoundedCornerShape(6.dp)
                                                    )
                                                    .padding(horizontal = 8.dp, vertical = 5.dp)
                                            ) {
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(part.article, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                                    if (part.shelf.isNotEmpty()) {
                                                        Text("Полка: ${part.shelf}", fontSize = 11.sp, color = Color(0xFF1976D2), fontWeight = FontWeight.Bold)
                                                    }
                                                }
                                                Text(
                                                    text = "${part.qty} шт.",
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 13.sp,
                                                    color = if (part.qty > 0) Color(0xFF2E7D32) else Color.Gray,
                                                    modifier = Modifier.padding(horizontal = 8.dp)
                                                )
                                                if (part.qty > 0) {
                                                    OutlinedButton(
                                                        onClick = { scope.launch { partDao.updateQty(part.id, part.qty - 1) } },
                                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                                        modifier = Modifier.height(26.dp)
                                                    ) {
                                                        Text("-1", fontSize = 11.sp)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
        editingItemIndex?.let { idx ->
            AlertDialog(
                onDismissRequest = { editingItemIndex = null },
                title = { Text(itemsList[idx].second, fontSize = 16.sp) },
                text = {
                    OutlinedTextField(
                        value = manualArticleInput,
                        onValueChange = { manualArticleInput = it },
                        placeholder = { Text("OEM или артикул Mann...") },
                        singleLine = true
                    )
                },
                confirmButton = {
                    Button(onClick = {
                        updateItemCode(idx, manualArticleInput)
                        expandedIndex = idx
                        editingItemIndex = null
                    }) { Text("Сохранить") }
                },
                dismissButton = {
                    TextButton(onClick = { editingItemIndex = null }) { Text("Отмена") }
                }
            )
        }
    }
}

}
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdeoCatalogView(
    vin: String,
    onAssignToItem: (Int, String) -> Unit,
    onClose: () -> Unit
) {
    androidx.activity.compose.BackHandler(onBack = onClose)
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var isLoading by remember { mutableStateOf(true) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var debugDump by remember { mutableStateOf<String?>(null) }

    Surface(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            TopAppBar(
                title = { Text("Тест adeopro.ru", fontSize = 15.sp, fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Назад")
                    }
                },
                actions = {
                    Button(
                        onClick = {
                            webViewRef?.evaluateJavascript(
                                """
                                (function() {
                                    var info = 'URL: ' + window.location.href + '\n\n';
                                    var rows = document.querySelectorAll('tr, .product-item, .goods-item, .catalog-item, li, a');
                                    var lines = [];
                                    for (var i = 0; i < rows.length; i++) {
                                        var t = (rows[i].innerText || '').replace(/\s+/g, ' ').trim();
                                        if (t.length > 5 && t.length < 140 && /[A-Z0-9]{4,}/.test(t)) {
                                            var cls = rows[i].className || rows[i].tagName;
                                            lines.push('[' + cls + '] ' + t);
                                        }
                                        if (lines.length >= 45) break;
                                    }
                                    return info + lines.join('\n');
                                })();
                                """.trimIndent()
                            ) { result ->
                                val unescaped = result
                                    ?.removePrefix("\"")
                                    ?.removeSuffix("\"")
                                    ?.replace("\\n", "\n")
                                    ?.replace("\\\"", "\"")
                                    ?: "Пусто"
                                clipboard.setText(AnnotatedString(unescaped))
                                debugDump = unescaped
                                Toast.makeText(context, "Структура страницы скопирована!", Toast.LENGTH_SHORT).show()
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2E7D32)),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier.padding(end = 6.dp)
                    ) {
                        Text("Снять структуру ТО", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            )
            if (isLoading) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            Text(
                "1) Войдите в аккаунт adeopro.ru  2) Пробейте любой VIN и откройте список ТО  3) Нажмите «Снять структуру ТО»",
                fontSize = 11.sp,
                color = Color(0xFF1565C0),
                modifier = Modifier.fillMaxWidth().background(Color(0xFFE3F2FD)).padding(horizontal = 10.dp, vertical = 6.dp)
            )
            AndroidView(
                factory = { ctx ->
                    WebView(ctx).apply {
                        webViewRef = this
                        val cookieManager = CookieManager.getInstance()
                        cookieManager.setAcceptCookie(true)
                        cookieManager.setAcceptThirdPartyCookies(this, true)

                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.databaseEnabled = true
                        settings.javaScriptCanOpenWindowsAutomatically = true
                        settings.setSupportMultipleWindows(false)
                        settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW

                        webChromeClient = WebChromeClient()
                        webViewClient = object : WebViewClient() {
                            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                isLoading = true
                            }
                            override fun onPageFinished(view: WebView?, url: String?) {
                                isLoading = false
                                cookieManager.flush()
                                view?.evaluateJavascript(
                                    """
                                    (function() {
                                        var inputs = document.querySelectorAll('input[type="text"], input[type="search"]');
                                        for (var i = 0; i < inputs.length; i++) {
                                            var ph = (inputs[i].placeholder || '').toUpperCase();
                                            if (ph.indexOf('VIN') !== -1 || ph.indexOf('АРТИКУЛ') !== -1 || ph.indexOf('НОМЕР') !== -1) {
                                                if (!inputs[i].value) {
                                                    inputs[i].value = '$vin';
                                                    inputs[i].dispatchEvent(new Event('input', { bubbles: true }));
                                                }
                                            }
                                        }
                                    })();
                                    """.trimIndent(),
                                    null
                                )
                            }
                        }
                        loadUrl("https://adeopro.ru")
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
        }

        debugDump?.let { dump ->
            AlertDialog(
                onDismissRequest = { debugDump = null },
                title = { Text("Скопировано в буфер обмена", fontSize = 15.sp) },
                text = {
                    Column(modifier = Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState())) {
                        Text(dump, fontSize = 11.sp)
                    }
                },
                confirmButton = {
                    Button(onClick = { debugDump = null }) { Text("Закрыть") }
                }
            )
        }
    }
}
