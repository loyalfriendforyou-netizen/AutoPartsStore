package com.example.autopartsstore

import android.Manifest
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.room.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter

@Entity(tableName = "parts")
data class PartEntity(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val category: String,
    val article: String,
    val cleanSearchIndex: String,
    val qty: Int,
    val crosses: String,
    val cars: String,
    val shelf: String
)

@Dao
interface PartDao {
    @Query("SELECT * FROM parts WHERE (:onlyInStock = 0 OR qty > 0) AND (:query = '' OR cleanSearchIndex LIKE '%' || :query || '%' OR cars LIKE '%' || :rawQuery || '%') ORDER BY CASE WHEN qty > 0 THEN 0 ELSE 1 END, qty DESC LIMIT 150")
    fun searchParts(query: String, rawQuery: String, onlyInStock: Boolean): Flow<List<PartEntity>>

    @Query("SELECT * FROM parts WHERE cleanSearchIndex LIKE '%' || :cleanCode || '%' ORDER BY CASE WHEN qty > 0 THEN 0 ELSE 1 END, qty DESC")
    fun findAnalogsSorted(cleanCode: String): Flow<List<PartEntity>>

    @Query("SELECT * FROM parts WHERE LOWER(category) LIKE '%' || :catKey || '%' AND UPPER(cars) LIKE '%' || :carKey || '%' ORDER BY CASE WHEN qty > 0 THEN 0 ELSE 1 END, qty DESC LIMIT 30")
    fun findByCarAndCategory(catKey: String, carKey: String): Flow<List<PartEntity>>

    @Query("SELECT * FROM parts")
    suspend fun getAllParts(): List<PartEntity>

    @Insert
    suspend fun insertAll(parts: List<PartEntity>)

    @Query("DELETE FROM parts")
    suspend fun clearAll()

    @Query("UPDATE parts SET qty = :newQty WHERE id = :id")
    suspend fun updateQty(id: Int, newQty: Int)

    @Query("UPDATE parts SET shelf = :newShelf WHERE id = :id")
    suspend fun updateShelf(id: Int, newShelf: String)
}

@Database(entities = [PartEntity::class, VinRecord::class], version = 2, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun partDao(): PartDao
    abstract fun vinDao(): VinDao

    companion object {
        @Volatile private var INSTANCE: AppDatabase? = null
        fun get(context: Context): AppDatabase = INSTANCE ?: synchronized(this) {
            Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, "autoparts_db")
                .fallbackToDestructiveMigration()
                .build().also { INSTANCE = it }
        }
    }
}

fun normalizeCode(text: String): String = text.uppercase().replace(Regex("[^A-ZА-Я0-9]"), "")

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val db = AppDatabase.get(this)
        setContent {
            MaterialTheme {
                MainScreen(db.partDao(), db.vinDao())
            }
        }
    }
}
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(dao: PartDao, vinDao: VinDao) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    var searchQuery by remember { mutableStateOf("") }
    var onlyInStock by remember { mutableStateOf(false) }
    var editingShelfPart by remember { mutableStateOf<PartEntity?>(null) }
    var shelfInput by remember { mutableStateOf("") }

    var showScanner by remember { mutableStateOf(false) }
    var activeVin by remember { mutableStateOf<String?>(null) }
    var showVinHistory by remember { mutableStateOf(false) }

    val detectedVin = remember(searchQuery) { extractVin(searchQuery) }
    val cleanQ = remember(searchQuery) { normalizeCode(searchQuery) }
    val parts by dao.searchParts(cleanQ, searchQuery.trim(), onlyInStock).collectAsState(initial = emptyList())
    val savedVins by vinDao.getAllVins().collectAsState(initial = emptyList())

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) showScanner = true
        else Toast.makeText(context, "Нужен доступ к камере для сканера", Toast.LENGTH_SHORT).show()
    }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        uri?.let {
            scope.launch(Dispatchers.IO) {
                try {
                    val list = mutableListOf<PartEntity>()
                    context.contentResolver.openInputStream(it)?.use { stream ->
                        val reader = BufferedReader(InputStreamReader(stream, Charsets.UTF_8))
                        var isFirst = true
                        reader.forEachLine { line ->
                            val cleanLine = line.removePrefix("\uFEFF")
                            if (isFirst) { isFirst = false; return@forEachLine }
                            val cols = cleanLine.split(";")
                            if (cols.size >= 3) {
                                val cat = cols.getOrElse(0) { "" }.trim()
                                val art = cols.getOrElse(1) { "" }.trim()
                                val qty = cols.getOrElse(2) { "0" }.trim().toIntOrNull() ?: 0
                                val cross = cols.getOrElse(3) { "" }.trim()
                                val car = cols.getOrElse(4) { "" }.trim()
                                val shelf = cols.getOrElse(5) { "" }.trim()
                                if (art.isNotEmpty()) {
                                    list.add(PartEntity(
                                        category = cat,
                                        article = art,
                                        cleanSearchIndex = normalizeCode("$art $cross"),
                                        qty = qty,
                                        crosses = cross,
                                        cars = car,
                                        shelf = shelf
                                    ))
                                }
                            }
                        }
                    }
                    dao.clearAll()
                    dao.insertAll(list)
                    withContext(Dispatchers.Main) {
                        Toast.makeText(context, "Загружено позиций: ${list.size}", Toast.LENGTH_LONG).show()
                    }
                } catch (e: Exception) {
                    withContext(Dispatchers.Main) {
                        Toast.makeText(context, "Ошибка: ${e.message}", Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri: Uri? ->
        uri?.let {
            scope.launch(Dispatchers.IO) {
                val all = dao.getAllParts()
                context.contentResolver.openOutputStream(it)?.use { stream ->
                    val writer = OutputStreamWriter(stream, Charsets.UTF_8)
                    writer.write("\uFEFFКатегория;Бренд и Артикул;Остаток;Кроссы и OEM;Применимость;Полка\n")
                    all.forEach { p ->
                        writer.write("${p.category};${p.article};${p.qty};${p.crosses};${p.cars};${p.shelf}\n")
                    }
                    writer.flush()
                }
                withContext(Dispatchers.Main) {
                    Toast.makeText(context, "База выгружена!", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("АвтоСклад 3.0", fontWeight = FontWeight.Bold) },
                actions = {
                    IconButton(onClick = { showVinHistory = true }) {
                        Icon(Icons.Default.History, contentDescription = "История VIN")
                    }
                    IconButton(onClick = { importLauncher.launch("*/*") }) {
                        Icon(Icons.Default.FileUpload, contentDescription = "Загрузить базу")
                    }
                    IconButton(onClick = { exportLauncher.launch("baza_updated.csv") }) {
                        Icon(Icons.Default.FileDownload, contentDescription = "Выгрузить базу")
                    }
                }
            )
        }
    ) { padding ->
        Column(modifier = Modifier.padding(padding).fillMaxSize().padding(horizontal = 12.dp)) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("VIN, артикул, Mann, OEM или штрихкод...") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Default.Clear, contentDescription = "Очистить")
                            }
                        }
                        IconButton(onClick = { cameraPermissionLauncher.launch(Manifest.permission.CAMERA) }) {
                            Icon(Icons.Default.PhotoCamera, contentDescription = "Сканер СТС и штрихкодов", tint = Color(0xFF1976D2))
                        }
                    }
                },
                singleLine = true
            )

            if (detectedVin != null) {
                Button(
                    onClick = {
                        clipboard.setText(AnnotatedString(detectedVin))
                        activeVin = detectedVin
                    },
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1976D2))
                ) {
                    Icon(Icons.Default.DirectionsCar, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Открыть карту ТО (7 пунктов): $detectedVin", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
            ) {
                FilterChip(
                    selected = onlyInStock,
                    onClick = { onlyInStock = !onlyInStock },
                    label = { Text("Только в наличии") }
                )
                Spacer(Modifier.weight(1f))
                Text("Показано: ${parts.size}", fontSize = 12.sp, color = Color.Gray)
            }
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxSize()) {
                items(parts, key = { it.id }) { part ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = if (part.qty > 0) Color(0xFFEFF8F1) else Color(0xFFF5F5F5)
                        )
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(part.category, fontSize = 11.sp, color = Color.Gray)
                                    Text(part.article, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                                }
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (part.shelf.isNotEmpty()) Color(0xFF1976D2) else Color(0xFFE0E0E0),
                                    modifier = Modifier.clickable {
                                        editingShelfPart = part
                                        shelfInput = part.shelf
                                    }
                                ) {
                                    Text(
                                        text = if (part.shelf.isNotEmpty()) "Полка: ${part.shelf}" else "+ Полка",
                                        color = if (part.shelf.isNotEmpty()) Color.White else Color.Black,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.sp,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                    )
                                }
                            }

                            if (part.crosses.isNotEmpty()) {
                                Text("Кроссы: ${part.crosses}", fontSize = 12.sp, color = Color(0xFF424242), modifier = Modifier.padding(top = 4.dp))
                            }
                            if (part.cars.isNotEmpty()) {
                                Text("Авто: ${part.cars}", fontSize = 12.sp, color = Color(0xFF616161), modifier = Modifier.padding(top = 2.dp))
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                            ) {
                                Text(
                                    text = "Остаток: ${part.qty} шт.",
                                    fontWeight = FontWeight.Bold,
                                    color = if (part.qty > 0) Color(0xFF2E7D32) else Color(0xFFC62828),
                                    fontSize = 15.sp
                                )
                                Spacer(Modifier.weight(1f))
                                OutlinedButton(
                                    onClick = { if (part.qty > 0) scope.launch { dao.updateQty(part.id, part.qty - 1) } },
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                    modifier = Modifier.height(34.dp)
                                ) { Text("-1 Списать", fontSize = 12.sp) }
                                Spacer(Modifier.width(8.dp))
                                OutlinedButton(
                                    onClick = { scope.launch { dao.updateQty(part.id, part.qty + 1) } },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                    modifier = Modifier.height(34.dp)
                                ) { Text("+1", fontSize = 12.sp) }
                            }
                        }
                    }
                }
            }
        }

        editingShelfPart?.let { part ->
            AlertDialog(
                onDismissRequest = { editingShelfPart = null },
                title = { Text("Полка для ${part.article}") },
                text = {
                    OutlinedTextField(
                        value = shelfInput,
                        onValueChange = { shelfInput = it },
                        placeholder = { Text("Например: А-03 или Стеллаж 2") },
                        singleLine = true
                    )
                },
                confirmButton = {
                    Button(onClick = {
                        scope.launch { dao.updateShelf(part.id, shelfInput.trim()) }
                        editingShelfPart = null
                    }) { Text("Сохранить") }
                },
                dismissButton = {
                    TextButton(onClick = { editingShelfPart = null }) { Text("Отмена") }
                }
            )
        }

        if (showVinHistory) {
            AlertDialog(
                onDismissRequest = { showVinHistory = false },
                title = { Text("Сохранённые машины (VIN)") },
                text = {
                    if (savedVins.isEmpty()) {
                        Text("История пока пуста. Отсканируйте СТС или введите VIN в поиск.")
                    } else {
                        LazyColumn(modifier = Modifier.heightIn(max = 350.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(savedVins) { item ->
                                Card(
                                    modifier = Modifier.fillMaxWidth().clickable {
                                        showVinHistory = false
                                        activeVin = item.vin
                                    }
                                ) {
                                    Column(modifier = Modifier.padding(10.dp)) {
                                        Text(item.vin, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                        if (item.carNote.isNotEmpty()) {
                                            Text(item.carNote, fontSize = 12.sp, color = Color(0xFF1976D2))
                                        }
                                    }
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showVinHistory = false }) { Text("Закрыть") }
                }
            )
        }

    }   
        if (showScanner) {
            CameraScannerDialog(
                onResultFound = { code, isVin ->
                    showScanner = false
                    searchQuery = code
                    if (isVin) {
                        clipboard.setText(AnnotatedString(code))
                        activeVin = code
                    }
                },
                onDismiss = { showScanner = false }
            )
        }

        activeVin?.let { vin ->
            VinMaintenanceDialog(
                vin = vin,
                partDao = dao,
                vinDao = vinDao,
                onEditShelf = { part ->
                    editingShelfPart = part
                    shelfInput = part.shelf
                },
                onDismiss = { activeVin = null }
            )
        }
}
