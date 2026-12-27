package com.example.autopartsstore

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.room.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import org.json.JSONObject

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
    BackHandler(onBack = onDismiss)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val savedRecord by vinDao.observeVin(vin).collectAsState(initial = null)
    val record = savedRecord ?: VinRecord(vin = vin)

    var carNoteInput by remember(record.carNote) { mutableStateOf(record.carNote) }
    var expandedIndex by remember { mutableStateOf<Int?>(null) }
    var editingItemIndex by remember { mutableStateOf<Int?>(null) }
    var manualArticleInput by remember { mutableStateOf("") }

    var isAutoParsing by remember { mutableStateOf(false) }
    var parseStatusText by remember { mutableStateOf("") }
    var showLoginBrowser by remember { mutableStateOf(false) }

    // Автозапуск фонового парсера, если машина новая (артикулы ещё пустые)
    LaunchedEffect(vin) {
        val existing = vinDao.getVin(vin)
        if (existing == null) {
            vinDao.saveVin(VinRecord(vin = vin))
            isAutoParsing = true
            parseStatusText = "Ищу авто и запчасти ТО на adeopro.ru..."
        } else if (existing.oilFilter.isEmpty() && existing.airFilter.isEmpty() && existing.frontPads.isEmpty()) {
            isAutoParsing = true
            parseStatusText = "Подбираю запчасти ТО по VIN..."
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

    if (showLoginBrowser) {
        AdeoLoginDialog(onClose = {
            showLoginBrowser = false
            isAutoParsing = true
            parseStatusText = "Повторный поиск на adeopro.ru..."
        })
        return
    }
    if (isAutoParsing) {
        Box(modifier = Modifier.size(1.dp)) {
            AndroidView(factory = { ctx ->
                WebView(ctx).apply {
                    val cm = CookieManager.getInstance()
                    cm.setAcceptCookie(true)
                    cm.setAcceptThirdPartyCookies(this, true)
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.databaseEnabled = true
                    settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW

                    var step = 0
                    webViewClient = object : WebViewClient() {
                        override fun onPageFinished(view: WebView?, url: String?) {
                            super.onPageFinished(view, url)
                            cm.flush()
                            val currentUrl = url ?: ""

                            if (step == 0 && currentUrl.contains("adeopro.ru")) {
                                step = 1
                                view?.evaluateJavascript(
                                    """
                                    (function() {
                                        var inputs = document.querySelectorAll('input[type="text"], input[type="search"]');
                                        for (var i = 0; i < inputs.length; i++) {
                                            var ph = (inputs[i].placeholder || '').toUpperCase();
                                            if (ph.indexOf('VIN') !== -1 || ph.indexOf('АРТИКУЛ') !== -1 || ph.indexOf('НОМЕР') !== -1) {
                                                inputs[i].value = '$vin';
                                                inputs[i].dispatchEvent(new Event('input', { bubbles: true }));
                                                var form = inputs[i].closest('form');
                                                if (form) { form.submit(); return 'SUBMITTED'; }
                                                var btn = document.querySelector('button[type="submit"], .search-btn, .btn-search');
                                                if (btn) { btn.click(); return 'CLICKED'; }
                                            }
                                        }
                                        return 'NO_INPUT';
                                    })();
                                    """.trimIndent()
                                ) { res ->
                                    if (res?.contains("NO_INPUT") == true) {
                                        parseStatusText = "Требуется вход в adeopro.ru"
                                        isAutoParsing = false
                                    }
                                }
                            } else if (step >= 1) {
                                view?.postDelayed({
                                    view.evaluateJavascript(
                                        """
                                        (function() {
                                            var bodyText = document.body.innerText || '';
                                            var carMatch = bodyText.match(/Автомобиль\s+([^\n\r]+)/i);
                                            var carName = carMatch ? carMatch[1].trim() : '';

                                            var result = { car: carName, oil: '', air: '', cabin: '', fuel: '', spark: '', front: '', rear: '', links: {} };
                                            var allLinks = document.querySelectorAll('a');
                                            for (var i = 0; i < allLinks.length; i++) {
                                                var txt = (allLinks[i].innerText || '').trim().toLowerCase();
                                                var href = allLinks[i].href || '';
                                                if (txt.indexOf('фильтр масляный') !== -1) result.links.oil = href;
                                                if (txt.indexOf('фильтр воздушный') !== -1) result.links.air = href;
                                                if (txt.indexOf('фильтр салонный') !== -1) result.links.cabin = href;
                                                if (txt.indexOf('фильтр топливный') !== -1) result.links.fuel = href;
                                                if (txt.indexOf('свечи зажигания') !== -1) result.links.spark = href;
                                                if (txt.indexOf('колодки тормозные') !== -1) result.links.pads = href;
                                            }
                                            var rows = document.querySelectorAll('tr, .unit-item, .detail-item, td');
                                            for (var j = 0; j < rows.length; j++) {
                                                var rowTxt = (rows[j].innerText || '').replace(/\s+/g, ' ').trim();
                                                var oemMatch = rowTxt.match(/\b([A-Z0-9]{5,14})\b/);
                                                if (oemMatch) {
                                                    var code = oemMatch[1];
                                                    if (!/[0-9]/.test(code) || code === '$vin') continue;
                                                    var low = rowTxt.toLowerCase();
                                                    if (!result.oil && low.indexOf('маслян') !== -1 && low.indexOf('фильтр') !== -1) result.oil = code;
                                                    if (!result.air && low.indexOf('воздушн') !== -1 && low.indexOf('фильтр') !== -1) result.air = code;
                                                    if (!result.cabin && low.indexOf('салон') !== -1 && low.indexOf('фильтр') !== -1) result.cabin = code;
                                                    if (!result.fuel && low.indexOf('топливн') !== -1 && low.indexOf('фильтр') !== -1) result.fuel = code;
                                                    if (!result.spark && low.indexOf('свеч') !== -1) result.spark = code;
                                                    if (!result.front && low.indexOf('колодк') !== -1 && low.indexOf('перед') !== -1) result.front = code;
                                                    if (!result.rear && low.indexOf('колодк') !== -1 && low.indexOf('зад') !== -1) result.rear = code;
                                                    if (!result.front && low.indexOf('колодк') !== -1) result.front = code;
                                                }
                                            }
                                            return JSON.stringify(result);
                                        })();
                                        """.trimIndent()
                                    ) { jsonRaw ->
                                        try {
                                            val cleanJson = jsonRaw
                                                ?.removePrefix("\"")
                                                ?.removeSuffix("\"")
                                                ?.replace("\\\"", "\"")
                                                ?.replace("\\\\", "\\")
                                                ?: "{}"
                                            val obj = JSONObject(cleanJson)
                                            val car = obj.optString("car", "")
                                            val links = obj.optJSONObject("links")

                                            scope.launch {
                                                val cur = vinDao.getVin(vin) ?: VinRecord(vin = vin)
                                                val updated = cur.copy(
                                                    carNote = if (car.isNotEmpty() && cur.carNote.isEmpty()) car else cur.carNote,
                                                    oilFilter = obj.optString("oil").ifEmpty { cur.oilFilter },
                                                    airFilter = obj.optString("air").ifEmpty { cur.airFilter },
                                                    cabinFilter = obj.optString("cabin").ifEmpty { cur.cabinFilter },
                                                    fuelFilter = obj.optString("fuel").ifEmpty { cur.fuelFilter },
                                                    sparkPlugs = obj.optString("spark").ifEmpty { cur.sparkPlugs },
                                                    frontPads = obj.optString("front").ifEmpty { cur.frontPads },
                                                    rearPads = obj.optString("rear").ifEmpty { cur.rearPads },
                                                    updatedAt = System.currentTimeMillis()
                                                )
                                                vinDao.saveVin(updated)
                                            }

                                            val linkKeys = listOf("oil", "air", "cabin", "fuel", "spark", "pads")
                                            if (links != null && step <= linkKeys.size) {
                                                val nextUrl = links.optString(linkKeys[step - 1], "")
                                                step++
                                                if (nextUrl.startsWith("http")) {
                                                    parseStatusText = "Читаю раздел ТО (${step - 1}/6)..."
                                                    view.loadUrl(nextUrl)
                                                    return@evaluateJavascript
                                                }
                                            }

                                            if (step <= 7 && obj.optString("oil").isEmpty() && obj.optString("air").isEmpty()) {
                                                step = 8
                                                parseStatusText = "Проверяю резервный каталог..."
                                                view.loadUrl("https://parts66.ru")
                                            } else {
                                                isAutoParsing = false
                                                parseStatusText = ""
                                            }
                                        } catch (_: Exception) {
                                            isAutoParsing = false
                                            parseStatusText = ""
                                        }
                                    }
                                }, 1800)
                            }
                        }
                    }
                    loadUrl("https://adeopro.ru")
                }
            })
        }
    }
        Surface(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.height(34.dp)
                ) {
                    Icon(Icons.Default.ArrowBack, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Назад", fontSize = 12.sp)
                }

                Spacer(Modifier.weight(1f))

                OutlinedButton(
                    onClick = {
                        isAutoParsing = true
                        parseStatusText = "Обновляю данные по VIN..."
                    },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.height(34.dp)
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                }

                Spacer(Modifier.width(6.dp))

                Button(
                    onClick = { showLoginBrowser = true },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1976D2)),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    modifier = Modifier.height(34.dp)
                ) {
                    Icon(Icons.Default.VpnKey, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Вход в Adeo", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }

            if (isAutoParsing) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                if (parseStatusText.isNotEmpty()) {
                    Text(
                        text = parseStatusText,
                        fontSize = 12.sp,
                        color = Color(0xFF1565C0),
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFFE3F2FD), RoundedCornerShape(6.dp))
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }

            OutlinedTextField(
                value = carNoteInput,
                onValueChange = {
                    carNoteInput = it
                    scope.launch { vinDao.saveVin(record.copy(carNote = it)) }
                },
                placeholder = { Text("Авто / Госномер / Примечание...", fontSize = 13.sp) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )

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
                                    text = if (savedCode.isNotEmpty()) "OEM/Артикул: $savedCode" else "Не найдено (нажмите для ввода)",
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
                                verticalArrangement = Arrangement.spacedBy(3.dp)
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
                                                    RoundedCornerShape(4.dp)
                                                )
                                                .padding(horizontal = 8.dp, vertical = 4.dp)
                                        ) {
                                            Text(
                                                text = part.article,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 12.sp,
                                                modifier = Modifier.weight(1f)
                                            )
                                            if (part.shelf.isNotEmpty()) {
                                                Text(
                                                    text = "[${part.shelf}]",
                                                    fontSize = 11.sp,
                                                    color = Color(0xFF1976D2),
                                                    fontWeight = FontWeight.Bold,
                                                    modifier = Modifier.padding(end = 6.dp)
                                                )
                                            }
                                            Text(
                                                text = "${part.qty} шт.",
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 12.sp,
                                                color = if (part.qty > 0) Color(0xFF2E7D32) else Color.Gray,
                                                modifier = Modifier.padding(end = 6.dp)
                                            )
                                            if (part.qty > 0) {
                                                OutlinedButton(
                                                    onClick = { scope.launch { partDao.updateQty(part.id, part.qty - 1) } },
                                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                                    modifier = Modifier.height(24.dp)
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdeoLoginDialog(onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    Surface(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFFE3F2FD))
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Text("Войдите в adeopro.ru и нажмите «Готово»", fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Button(
                    onClick = onClose,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2E7D32)),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    modifier = Modifier.height(34.dp)
                ) {
                    Text("Готово", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
            AndroidView(
                factory = { ctx ->
                    WebView(ctx).apply {
                        val cm = CookieManager.getInstance()
                        cm.setAcceptCookie(true)
                        cm.setAcceptThirdPartyCookies(this, true)
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.databaseEnabled = true
                        webChromeClient = WebChromeClient()
                        webViewClient = object : WebViewClient() {
                            override fun onPageFinished(view: WebView?, url: String?) {
                                cm.flush()
                            }
                        }
                        loadUrl("https://adeopro.ru")
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}
