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
