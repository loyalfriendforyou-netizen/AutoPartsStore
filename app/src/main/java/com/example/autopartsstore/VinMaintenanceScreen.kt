package com.example.autopartsstore

import android.content.Intent
import android.net.Uri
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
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
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    val savedRecord by vinDao.observeVin(vin).collectAsState(initial = null)
    val record = savedRecord ?: VinRecord(vin = vin)

    var carNoteInput by remember(record.carNote) { mutableStateOf(record.carNote) }
    var expandedIndex by remember { mutableStateOf<Int?>(null) }
    var editingItemIndex by remember { mutableStateOf<Int?>(null) }
    var manualArticleInput by remember { mutableStateOf("") }

    var isAutoParsing by remember { mutableStateOf(false) }
    var parseStatusText by remember { mutableStateOf("") }
    var parserAttempt by remember { mutableStateOf(0) }

    LaunchedEffect(vin) {
        val existing = vinDao.getVin(vin)
        if (existing == null) {
            vinDao.saveVin(VinRecord(vin = vin))
            isAutoParsing = true
            parseStatusText = "AutoOstrov: определяю авто и список ТО..."
        } else if (existing.oilFilter.isEmpty() && existing.airFilter.isEmpty() && existing.frontPads.isEmpty()) {
            isAutoParsing = true
            parseStatusText = "AutoOstrov: ищу запчасти ТО..."
        }
    }

    LaunchedEffect(isAutoParsing, parserAttempt) {
        if (isAutoParsing) {
            delay(35000)
            if (isAutoParsing) {
                isAutoParsing = false
                parseStatusText = ""
            }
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
        key(parserAttempt) {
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
                        settings.userAgentString = "Mozilla/5.0 (Linux; Android 14; SM-S918B) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

                        val tasks = listOf(
                            Triple("oil", "Фильтры", "маслян"),
                            Triple("air", "Фильтры", "воздушн"),
                            Triple("cabin", "Фильтры", "салон"),
                            Triple("fuel", "Фильтры", "топливн"),
                            Triple("spark", "Свеча зажигания", ""),
                            Triple("front", "Колодки тормозные", "передн"),
                            Triple("rear", "Колодки тормозные", "задн")
                        )
                        var taskIdx = 0
                        var subStep = 0
                        var toRootUrl = ""

                        fun stepLoop(webView: WebView) {
                            webView.postDelayed({
                                webView.evaluateJavascript(
                                    """
                                    (function() {
                                        var txt = document.body.innerText || '';
                                        var hasCap = /я не робот|подтвердите, что вы не робот|smartcaptcha|recaptcha/i.test(txt);
                                        if (hasCap) return JSON.stringify({ state: 'CAPTCHA' });

                                        var lines = txt.split('\n').map(function(s){ return s.trim(); }).filter(Boolean);
                                        var carModel = '';
                                        for (var i = 0; i < lines.length; i++) {
                                            if (/^[A-Z0-9\-\s]{2,25}\s*\[[A-Z0-9]+\]/.test(lines[i])) {
                                                carModel = lines[i];
                                                break;
                                            }
                                        }

                                        var btns = document.querySelectorAll('button, a, div');
                                        for (var b = 0; b < btns.length; b++) {
                                            if ((btns[b].innerText || '').trim() === 'Выбрать') {
                                                btns[b].click();
                                                return JSON.stringify({ state: 'CLICKED_SELECT', car: carModel });
                                            }
                                        }

                                        for (var d = 0; d < btns.length; d++) {
                                            if ((btns[d].innerText || '').trim() === 'Детали ТО') {
                                                btns[d].click();
                                                return JSON.stringify({ state: 'CLICKED_TO', car: carModel, url: window.location.href });
                                            }
                                        }

                                        var foundOem = '';
                                        for (var j = 0; j < lines.length; j++) {
                                            var low = lines[j].toLowerCase();
                                            if (low.indexOf('болт') !== -1 || low.indexOf('гайк') !== -1 || low.indexOf('шайб') !== -1 || low.indexOf('кронштейн') !== -1 || low.indexOf('корпус') !== -1 || low.indexOf('датчик') !== -1 || low.indexOf('пробка') !== -1) {
                                                continue;
                                            }
                                            if (low.indexOf('фильтр') !== -1 || low.indexOf('элемент') !== -1 || low.indexOf('свеча') !== -1 || low.indexOf('колодк') !== -1) {
                                                for (var k = j; k <= Math.min(j + 4, lines.length - 1); k++) {
                                                    var m = lines[k].match(/\b([A-Z0-9]{4,6}[\-\s]?[A-Z0-9]{4,8})\b/);
                                                    if (m && /[0-9]/.test(m[1]) && m[1].replace(/[\-\s]/g,'') !== '$vin') {
                                                        foundOem = m[1];
                                                        break;
                                                    }
                                                }
                                                if (foundOem) break;
                                            }
                                        }

                                        return JSON.stringify({ state: 'READY', car: carModel, oem: foundOem, url: window.location.href });
                                    })();
                                    """.trimIndent()
                                ) { raw ->
                                    try {
                                        val clean = raw?.removePrefix("\"")?.removeSuffix("\"")
                                            ?.replace("\\\"", "\"")?.replace("\\\\", "\\") ?: "{}"
                                        val obj = JSONObject(clean)
                                        val state = obj.optString("state", "")
                                        val car = obj.optString("car", "")

                                        if (state == "CAPTCHA") {
                                            isAutoParsing = false
                                            parseStatusText = ""
                                            Toast.makeText(context, "Запрос капчи — нажмите кнопку AutoOstrov сверху", Toast.LENGTH_LONG).show()
                                            return@evaluateJavascript
                                        }

                                        if (car.isNotEmpty()) {
                                            scope.launch {
                                                val cur = vinDao.getVin(vin) ?: VinRecord(vin = vin)
                                                if (cur.carNote.isEmpty()) vinDao.saveVin(cur.copy(carNote = car))
                                            }
                                        }

                                        if (state == "CLICKED_SELECT") {
                                            parseStatusText = "AutoOstrov: открываю каталог авто..."
                                            stepLoop(webView)
                                            return@evaluateJavascript
                                        }

                                        if (state == "CLICKED_TO") {
                                            parseStatusText = "AutoOstrov: зашёл в Детали ТО..."
                                            subStep = 1
                                            stepLoop(webView)
                                            return@evaluateJavascript
                                        }
                                        if (state == "READY") {
                                            if (toRootUrl.isEmpty() && obj.optString("url").contains("/pc/")) {
                                                toRootUrl = obj.optString("url")
                                            }

                                            if (subStep == 3 && taskIdx < tasks.size) {
                                                val oem = obj.optString("oem", "")
                                                val key = tasks[taskIdx].first
                                                if (oem.isNotEmpty()) {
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
                                                taskIdx++
                                                subStep = 1
                                                if (taskIdx < tasks.size && toRootUrl.isNotEmpty()) {
                                                    webView.loadUrl(toRootUrl)
                                                    stepLoop(webView)
                                                    return@evaluateJavascript
                                                }
                                            }

                                            if (taskIdx >= tasks.size) {
                                                isAutoParsing = false
                                                parseStatusText = ""
                                                return@evaluateJavascript
                                            }

                                            val (_, groupName, subWord) = tasks[taskIdx]
                                            parseStatusText = "AutoOstrov: ищу ${taskIdx + 1}/7 ($groupName)..."

                                            if (subStep == 1) {
                                                subStep = if (subWord.isEmpty()) 3 else 2
                                                webView.evaluateJavascript(
                                                    """
                                                    (function() {
                                                        var els = document.querySelectorAll('div, a, span, p');
                                                        for (var i = 0; i < els.length; i++) {
                                                            var t = (els[i].innerText || '').trim();
                                                            if (t.indexOf('$groupName') === 0 && t.length < 40) {
                                                                els[i].click();
                                                                return 'OK';
                                                            }
                                                        }
                                                        return 'MISS';
                                                    })();
                                                    """.trimIndent()
                                                ) { stepLoop(webView) }
                                                return@evaluateJavascript
                                            } else if (subStep == 2) {
                                                subStep = 3
                                                webView.evaluateJavascript(
                                                    """
                                                    (function() {
                                                        var els = document.querySelectorAll('div, a, span, p, li');
                                                        for (var i = 0; i < els.length; i++) {
                                                            var t = (els[i].innerText || '').trim().toLowerCase();
                                                            if (t.indexOf('$subWord') !== -1 && t.length < 55) {
                                                                els[i].click();
                                                                return 'OK';
                                                            }
                                                        }
                                                        return 'MISS';
                                                    })();
                                                    """.trimIndent()
                                                ) { stepLoop(webView) }
                                                return@evaluateJavascript
                                            }
                                        }

                                        stepLoop(webView)
                                    } catch (_: Exception) {
                                        isAutoParsing = false
                                        parseStatusText = ""
                                    }
                                }
                            }, 1600)
                        }

                        webChromeClient = WebChromeClient()
                        var started = false
                        webViewClient = object : WebViewClient() {
                            override fun onPageFinished(view: WebView?, url: String?) {
                                super.onPageFinished(view, url)
                                cm.flush()
                                if (!started) {
                                    started = true
                                    view?.postDelayed({
                                        view.evaluateJavascript(
                                            """
                                            (function() {
                                                Object.defineProperty(navigator, 'webdriver', { get: () => undefined });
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
                                            stepLoop(view)
                                        }
                                    }, 1400)
                                }
                            }
                        }
                        loadUrl("https://autoostrov.by")
                    }
                })
            }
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
                        parserAttempt++
                        isAutoParsing = true
                        parseStatusText = "AutoOstrov: повторный поиск..."
                    },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    modifier = Modifier.height(34.dp)
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                }

                Spacer(Modifier.width(6.dp))

                Button(
                    onClick = {
                        clipboard.setText(AnnotatedString(vin))
                        Toast.makeText(context, "VIN скопирован! Вставьте в поиск на сайте", Toast.LENGTH_SHORT).show()
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://autoostrov.by"))
                        context.startActivity(intent)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1976D2)),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.height(34.dp)
                ) {
                    Icon(Icons.Default.Public, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("AutoOstrov", fontSize = 12.sp, fontWeight = FontWeight.Bold)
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
                                    val clip = clipboard.getText()?.text?.trim() ?: ""
                                    if (savedCode.isEmpty() && analogs.isEmpty() && clip.length in 4..20 && clip != vin) {
                                        updateItemCode(idx, clip)
                                        expandedIndex = idx
                                        Toast.makeText(context, "Вставлен артикул: $clip", Toast.LENGTH_SHORT).show()
                                    } else if (savedCode.isEmpty() && analogs.isEmpty()) {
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
