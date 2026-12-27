package com.example.autopartsstore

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
    var showCaptchaBrowser by remember { mutableStateOf(false) }

    LaunchedEffect(vin) {
        val existing = vinDao.getVin(vin)
        if (existing == null) {
            vinDao.saveVin(VinRecord(vin = vin))
            isAutoParsing = true
            parseStatusText = "AutoOstrov: определяю авто по VIN..."
        } else if (existing.oilFilter.isEmpty() && existing.airFilter.isEmpty() && existing.carNote.isEmpty()) {
            isAutoParsing = true
            parseStatusText = "AutoOstrov: подбираю запчасти ТО..."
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

    val categoryKeywords = listOf("маслян", "воздушн", "салон", "топливн", "свечи", "передние", "задние")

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

                    var stage = 0
                    val targetCategories = listOf(
                        "oil" to listOf("маслян"),
                        "air" to listOf("воздушн"),
                        "cabin" to listOf("салон"),
                        "fuel" to listOf("топливн"),
                        "spark" to listOf("свеч"),
                        "front" to listOf("передн", "колодк"),
                        "rear" to listOf("задн", "колодк")
                    )
                    var catIndex = 0

                    fun runParserLoop(webView: WebView) {
                        webView.postDelayed({
                            webView.evaluateJavascript(
                                """
                                (function() {
                                    var txt = document.body.innerText || '';
                                    var hasCap = /капча|captcha|я не робот|robot|подтвердите, что вы/i.test(txt);
                                    var lines = txt.split('\n').map(function(s){ return s.trim(); }).filter(Boolean);
                                    var carModel = '';
                                    for (var i = 0; i < lines.length; i++) {
                                        if (/^[A-Z0-9\-\s]{2,25}\s*\[[A-Z0-9]+\]/.test(lines[i])) {
                                            carModel = lines[i];
                                            break;
                                        }
                                    }

                                    var foundOem = '';
                                    for (var j = 0; j < lines.length; j++) {
                                        var low = lines[j].toLowerCase();
                                        if (low.indexOf('болт') !== -1 || low.indexOf('гайк') !== -1 || low.indexOf('шайб') !== -1 || low.indexOf('кронштейн') !== -1 || low.indexOf('корпус') !== -1) {
                                            continue;
                                        }
                                        if (low.indexOf('фильтр') !== -1 || low.indexOf('элемент') !== -1 || low.indexOf('свеча') !== -1 || low.indexOf('колодк') !== -1) {
                                            for (var k = j; k <= Math.min(j + 3, lines.length - 1); k++) {
                                                var m = lines[k].match(/\b([A-Z0-9]{4,6}[\-\s]?[A-Z0-9]{4,8})\b/);
                                                if (m && /[0-9]/.test(m[1]) && m[1].replace(/[\-\s]/g,'') !== '$vin') {
                                                    foundOem = m[1];
                                                    break;
                                                }
                                            }
                                            if (foundOem) break;
                                        }
                                    }
                                    return JSON.stringify({ captcha: hasCap, url: window.location.href, car: carModel, oem: foundOem });
                                })();
                                """.trimIndent()
                            ) { raw ->
                                try {
                                    val clean = raw?.removePrefix("\"")?.removeSuffix("\"")
                                        ?.replace("\\\"", "\"")?.replace("\\\\", "\\") ?: "{}"
                                    val obj = JSONObject(clean)
                                    val car = obj.optString("car", "")
                                    val oem = obj.optString("oem", "")
                                    val curUrl = obj.optString("url", "")

                                    if (obj.optBoolean("captcha", false)) {
                                        isAutoParsing = false
                                        parseStatusText = ""
                                        showCaptchaBrowser = true
                                        return@evaluateJavascript
                                    }

                                    if (car.isNotEmpty()) {
                                        scope.launch {
                                            val cur = vinDao.getVin(vin) ?: VinRecord(vin = vin)
                                            if (cur.carNote.isEmpty()) {
                                                vinDao.saveVin(cur.copy(carNote = car))
                                            }
                                        }
                                    }

                                    if (stage == 1 && curUrl.contains("/pc/")) {
                                        stage = 2
                                    }
                                    if (stage >= 2) {
                                        if (oem.isNotEmpty() && catIndex > 0 && catIndex <= targetCategories.size) {
                                            val key = targetCategories[catIndex - 1].first
                                            scope.launch {
                                                val cur = vinDao.getVin(vin) ?: VinRecord(vin = vin)
                                                val upd = when (key) {
                                                    "oil" -> cur.copy(oilFilter = oem)
                                                    "air" -> cur.copy(airFilter = oem)
                                                    "cabin" -> cur.copy(cabinFilter = oem)
                                                    "fuel" -> cur.copy(fuelFilter = oem)
                                                    "spark" -> cur.copy(sparkPlugs = oem)
                                                    "front" -> cur.copy(frontPads = oem)
                                                    "rear" -> cur.copy(rearPads = oem)
                                                    else -> cur
                                                }
                                                vinDao.saveVin(upd.copy(updatedAt = System.currentTimeMillis()))
                                            }
                                        }

                                        if (catIndex < targetCategories.size) {
                                            val words = targetCategories[catIndex].second
                                            val w1 = words[0]
                                            val w2 = words.getOrElse(1) { "" }
                                            catIndex++
                                            parseStatusText = "AutoOstrov: ищу раздел $catIndex из 7..."

                                            webView.evaluateJavascript(
                                                """
                                                (function() {
                                                    var els = document.querySelectorAll('a, div, span, li');
                                                    for (var i = 0; i < els.length; i++) {
                                                        var t = (els[i].innerText || '').trim().toLowerCase();
                                                        if (t.length > 3 && t.length < 45 && t.indexOf('$w1') !== -1 && ('$w2' === '' || t.indexOf('$w2') !== -1)) {
                                                            els[i].click();
                                                            return 'CLICKED';
                                                        }
                                                    }
                                                    return 'NOT_FOUND';
                                                })();
                                                """.trimIndent()
                                            ) {
                                                runParserLoop(webView)
                                            }
                                            return@evaluateJavascript
                                        } else {
                                            isAutoParsing = false
                                            parseStatusText = ""
                                            return@evaluateJavascript
                                        }
                                    }

                                    if (stage < 4) {
                                        stage++
                                        runParserLoop(webView)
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

                    webViewClient = object : WebViewClient() {
                        override fun onPageFinished(view: WebView?, url: String?) {
                            super.onPageFinished(view, url)
                            cm.flush()
                            if (stage == 0) {
                                stage = 1
                                view?.postDelayed({
                                    view.evaluateJavascript(
                                        """
                                        (function() {
                                            var tabs = document.querySelectorAll('div, button, span, a');
                                            for (var t = 0; t < tabs.length; t++) {
                                                if ((tabs[t].innerText || '').trim() === 'По VIN коду') { tabs[t].click(); break; }
                                            }
                                            var inp = document.querySelector('input[placeholder*="VIN"], input[type="text"]');
                                            if (inp) {
                                                inp.value = '$vin';
                                                inp.dispatchEvent(new Event('input', { bubbles: true }));
                                                var btn = inp.parentElement ? inp.parentElement.querySelector('button, svg') : null;
                                                if (btn) btn.click();
                                            }
                                        })();
                                        """.trimIndent()
                                    ) {
                                        runParserLoop(view)
                                    }
                                }, 1500)
                            }
                        }
                    }
                    loadUrl("https://autoostrov.by")
                }
            })
        }
    }
    if (showCaptchaBrowser) {
        CaptchaCatalogDialog(
            vin = vin,
            onParsedFromPage = { parsedObj ->
                scope.launch {
                    val cur = vinDao.getVin(vin) ?: VinRecord(vin = vin)
                    vinDao.saveVin(cur.copy(
                        carNote = parsedObj.optString("car").ifEmpty { cur.carNote },
                        oilFilter = parsedObj.optString("oil").ifEmpty { cur.oilFilter },
                        airFilter = parsedObj.optString("air").ifEmpty { cur.airFilter },
                        cabinFilter = parsedObj.optString("cabin").ifEmpty { cur.cabinFilter },
                        fuelFilter = parsedObj.optString("fuel").ifEmpty { cur.fuelFilter },
                        sparkPlugs = parsedObj.optString("spark").ifEmpty { cur.sparkPlugs },
                        frontPads = parsedObj.optString("front").ifEmpty { cur.frontPads },
                        rearPads = parsedObj.optString("rear").ifEmpty { cur.rearPads },
                        updatedAt = System.currentTimeMillis()
                    ))
                }
                showCaptchaBrowser = false
                Toast.makeText(context, "Данные со страницы загружены!", Toast.LENGTH_SHORT).show()
            },
            onClose = { showCaptchaBrowser = false }
        )
        return
    }

    Surface(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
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
                        parseStatusText = "Повторный поиск по VIN..."
                    },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    modifier = Modifier.height(34.dp)
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                }

                Spacer(Modifier.width(6.dp))

                Button(
                    onClick = { showCaptchaBrowser = true },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1976D2)),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.height(34.dp)
                ) {
                    Icon(Icons.Default.Public, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Каталог / Капча", fontSize = 12.sp, fontWeight = FontWeight.Bold)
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

            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = carNoteInput,
                    onValueChange = {
                        carNoteInput = it
                        scope.launch { vinDao.saveVin(record.copy(carNote = it)) }
                    },
                    placeholder = { Text("Модель авто (например: SOLARIS) или госномер...", fontSize = 12.sp) },
                    modifier = Modifier.weight(1f),
                    singleLine = true
                )
                Spacer(Modifier.width(6.dp))
                IconButton(
                    onClick = {
                        scope.launch {
                            vinDao.saveVin(record.copy(carNote = carNoteInput, updatedAt = System.currentTimeMillis()))
                            Toast.makeText(context, "Карточка VIN сохранена в базу!", Toast.LENGTH_SHORT).show()
                        }
                    }
                ) {
                    Icon(Icons.Default.Save, contentDescription = "Сохранить всё", tint = Color(0xFF2E7D32))
                }
            }

            val carKeyword = remember(carNoteInput) {
                carNoteInput.trim().uppercase()
                    .split(" ", "-", "/", "[", "]")
                    .firstOrNull { it.length >= 3 && it !in listOf("HYUNDAI", "KIA", "TOYOTA", "LADA", "RENAULT", "NISSAN", "FORD", "SKODA", "VOLKSWAGEN") }
                    ?: carNoteInput.trim().uppercase().split(" ").firstOrNull().orEmpty()
            }

            itemsList.forEach { (idx, title, savedCode) ->
                val cleanCode = remember(savedCode) { normalizeCode(savedCode) }
                val catKey = categoryKeywords[idx]

                val analogs by remember(cleanCode, carKeyword) {
                    when {
                        cleanCode.length >= 3 -> partDao.findAnalogsSorted(cleanCode)
                        carKeyword.length >= 3 -> partDao.findByCarAndCategory(catKey, carKeyword)
                        else -> kotlinx.coroutines.flow.flowOf(emptyList())
                    }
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
                                    if (savedCode.isEmpty() && analogs.isEmpty()) {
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
                                    text = when {
                                        savedCode.isNotEmpty() -> "Артикул: $savedCode"
                                        analogs.isNotEmpty() -> "Подобрано по авто ($carKeyword)"
                                        else -> "Нажмите для ввода артикула"
                                    },
                                    fontSize = 12.sp,
                                    color = if (savedCode.isNotEmpty() || analogs.isNotEmpty()) Color(0xFF1565C0) else Color.Gray
                                )
                            }

                            if (savedCode.isNotEmpty() || analogs.isNotEmpty()) {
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
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(part.article, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                                if (part.cars.isNotEmpty() && savedCode.isEmpty()) {
                                                    Text(part.cars, fontSize = 10.sp, color = Color.Gray, maxLines = 1)
                                                }
                                            }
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
fun CaptchaCatalogDialog(
    vin: String,
    onParsedFromPage: (JSONObject) -> Unit,
    onClose: () -> Unit
) {
    BackHandler(onBack = onClose)
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    Surface(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFFE3F2FD))
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            ) {
                IconButton(onClick = onClose, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Default.ArrowBack, contentDescription = "Назад")
                }
                Text("Пройдите капчу / откройте ТО ->", fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Button(
                    onClick = {
                        webViewRef?.evaluateJavascript(
                            """
                            (function() {
                                var txt = document.body.innerText || '';
                                var lines = txt.split('\n').map(function(s){ return s.trim(); }).filter(Boolean);
                                var res = { car: '', oil: '', air: '', cabin: '', fuel: '', spark: '', front: '', rear: '' };
                                for (var i = 0; i < lines.length; i++) {
                                    if (!res.car && /^[A-Z0-9\-\s]{2,25}\s*\[[A-Z0-9]+\]/.test(lines[i])) {
                                        res.car = lines[i];
                                    }
                                    var low = lines[i].toLowerCase();
                                    if (low.indexOf('болт') !== -1 || low.indexOf('гайк') !== -1 || low.indexOf('шайб') !== -1) continue;
                                    var m = lines[i].match(/\b([A-Z0-9]{4,6}[\-\s]?[A-Z0-9]{4,8})\b/);
                                    if (m && /[0-9]/.test(m[1]) && m[1].replace(/[\-\s]/g,'') !== '$vin') {
                                        var code = m[1];
                                        if (!res.oil && low.indexOf('маслян') !== -1 && low.indexOf('фильтр') !== -1) res.oil = code;
                                        if (!res.air && low.indexOf('воздушн') !== -1 && low.indexOf('фильтр') !== -1) res.air = code;
                                        if (!res.cabin && low.indexOf('салон') !== -1 && low.indexOf('фильтр') !== -1) res.cabin = code;
                                        if (!res.fuel && low.indexOf('топливн') !== -1 && low.indexOf('фильтр') !== -1) res.fuel = code;
                                        if (!res.spark && low.indexOf('свеч') !== -1) res.spark = code;
                                        if (!res.front && low.indexOf('колодк') !== -1 && low.indexOf('перед') !== -1) res.front = code;
                                        if (!res.rear && low.indexOf('колодк') !== -1 && low.indexOf('зад') !== -1) res.rear = code;
                                    }
                                }
                                return JSON.stringify(res);
                            })();
                            """.trimIndent()
                        ) { raw ->
                            try {
                                val clean = raw?.removePrefix("\"")?.removeSuffix("\"")
                                    ?.replace("\\\"", "\"")?.replace("\\\\", "\\") ?: "{}"
                                onParsedFromPage(JSONObject(clean))
                            } catch (_: Exception) {
                                onClose()
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2E7D32)),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.height(34.dp)
                ) {
                    Text("Забрать ТО", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
            AndroidView(
                factory = { ctx ->
                    WebView(ctx).apply {
                        webViewRef = this
                        val cm = CookieManager.getInstance()
                        cm.setAcceptCookie(true)
                        cm.setAcceptThirdPartyCookies(this, true)
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        webChromeClient = WebChromeClient()
                        webViewClient = object : WebViewClient() {
                            override fun onPageFinished(view: WebView?, url: String?) {
                                super.onPageFinished(view, url)
                                view?.postDelayed({
                                    view.evaluateJavascript(
                                        """
                                        (function() {
                                            var tabs = document.querySelectorAll('div, button, span, a');
                                            for (var t = 0; t < tabs.length; t++) {
                                                if ((tabs[t].innerText || '').trim() === 'По VIN коду') { tabs[t].click(); break; }
                                            }
                                            var inp = document.querySelector('input[placeholder*="VIN"], input[type="text"]');
                                            if (inp && !inp.value) {
                                                inp.value = '$vin';
                                                inp.dispatchEvent(new Event('input', { bubbles: true }));
                                            }
                                        })();
                                        """.trimIndent(),
                                        null
                                    )
                                }, 1200)
                            }
                        }
                        loadUrl("https://autoostrov.by")
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}
