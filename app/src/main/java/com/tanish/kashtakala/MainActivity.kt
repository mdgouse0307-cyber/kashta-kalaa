package com.tanish.kashtakala

import android.app.Application
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.room.*
import androidx.sqlite.db.SupportSQLiteDatabase
import coil.compose.AsyncImage
import com.google.gson.Gson
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.*

// --- THEME ---
val WoodBrown = Color(0xFF5D4037)
val ForestGreen = Color(0xFF2E7D32)
val IvoryBack = Color(0xFFFFFBF0)
val SoftPurple = Color(0xFFEADDFF)

@Composable
fun KashtaKalaTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = WoodBrown,
            secondary = ForestGreen,
            background = IvoryBack,
            surfaceVariant = SoftPurple
        ),
        content = content
    )
}

@Composable
fun AestheticLogo() {
    Box(modifier = Modifier.fillMaxWidth().padding(vertical = 20.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "CHROMAWOOD",
                style = TextStyle(
                    brush = Brush.linearGradient(colors = listOf(WoodBrown, Color(0xFF8D6E63), ForestGreen)),
                    fontSize = 32.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 4.sp
                )
            )
            Text("PREMIUM WOODCRAFT", style = MaterialTheme.typography.labelSmall, color = Color.Gray, letterSpacing = 2.sp)
            HorizontalDivider(modifier = Modifier.width(40.dp).padding(top = 8.dp), thickness = 2.dp, color = WoodBrown)
        }
    }
}

// --- DATABASE ---
@Entity(tableName = "wood_types")
data class WoodType(@PrimaryKey(autoGenerate = true) val id: Int = 0, val name: String, val rate: Double)

@Entity(tableName = "quotes")
data class Quote(@PrimaryKey(autoGenerate = true) val id: Long = 0, val clientName: String, val totalCft: Double, val totalPrice: Double, val date: String, val itemsJson: String)

@Entity(tableName = "portfolio")
data class PortfolioItem(@PrimaryKey(autoGenerate = true) val id: Long = 0, val imageUri: String, val title: String, val date: String)

@Dao
interface WoodDao {
    @Query("SELECT * FROM wood_types ORDER BY name ASC")
    fun getAllWoodTypes(): Flow<List<WoodType>>
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertWood(wood: WoodType)
    @Query("SELECT COUNT(*) FROM wood_types")
    suspend fun getWoodCount(): Int
    @Query("SELECT * FROM quotes ORDER BY id DESC")
    fun getAllQuotes(): Flow<List<Quote>>
    @Insert
    suspend fun insertQuote(quote: Quote)
    @Delete
    suspend fun deleteQuote(quote: Quote)
    @Query("SELECT * FROM portfolio ORDER BY id DESC")
    fun getAllPortfolio(): Flow<List<PortfolioItem>>
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPortfolioItem(item: PortfolioItem)
}

@Database(entities = [WoodType::class, Quote::class, PortfolioItem::class], version = 11, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun woodDao(): WoodDao
    companion object {
        @Volatile private var INSTANCE: AppDatabase? = null
        fun getDatabase(context: Context): AppDatabase = INSTANCE ?: synchronized(this) {
            val instance = Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, "kk_db")
                .fallbackToDestructiveMigration()
                .addCallback(object : Callback() {
                    override fun onOpen(db: SupportSQLiteDatabase) {
                        super.onOpen(db)
                        CoroutineScope(Dispatchers.IO).launch {
                            val dao = getDatabase(context).woodDao()
                            if (dao.getWoodCount() == 0) {
                                dao.insertWood(WoodType(name = "Teak Wood", rate = 3500.0))
                                dao.insertWood(WoodType(name = "Rose Wood", rate = 4500.0))
                                dao.insertWood(WoodType(name = "Pine Wood", rate = 1200.0))
                            }
                        }
                    }
                }).build()
            INSTANCE = instance
            instance
        }
    }
}

// --- DATA MODELS & VIEWMODEL ---
data class FurnitureDesign(val name: String, val category: String, val imageRes: Int, val description: String, val estimatedCft: Double)
data class ProjectItem(val woodName: String, val dimensions: String, val netCft: Double, val price: Double)

class CalculatorViewModel(application: Application) : AndroidViewModel(application) {
    private val dao = AppDatabase.getDatabase(application).woodDao()
    val woodTypesFlow = dao.getAllWoodTypes()
    val savedQuotesFlow = dao.getAllQuotes()
    val portfolioFlow = dao.getAllPortfolio()

    var selectedWoodType by mutableStateOf(WoodType(name = "Select Wood", rate = 0.0))
    var length by mutableStateOf(""); var width by mutableStateOf(""); var thickness by mutableStateOf("")
    var ratePerCft by mutableStateOf(""); var autoFilledCft by mutableStateOf<Double?>(null)
    var currentProjectItems = mutableStateListOf<ProjectItem>()

    fun onWoodTypeSelected(wood: WoodType) {
        selectedWoodType = wood
        if (wood.rate > 0) ratePerCft = wood.rate.toString()
    }

    fun addItem() {
        val rate = ratePerCft.toDoubleOrNull() ?: 0.0
        val netCft = autoFilledCft ?: (((length.toDoubleOrNull() ?: 0.0) * (width.toDoubleOrNull() ?: 0.0) * (thickness.toDoubleOrNull() ?: 0.0)) / 144.0)
        if (netCft > 0) {
            currentProjectItems.add(ProjectItem(selectedWoodType.name, if (autoFilledCft != null) "Design Preset" else "${length}x${width}x${thickness}", netCft, netCft * 1.1 * rate))
            length = ""; width = ""; thickness = ""; autoFilledCft = null; selectedWoodType = WoodType(name = "Select Wood", rate = 0.0); ratePerCft = ""
        }
    }

    fun saveProject(name: String) {
        viewModelScope.launch {
            val total = currentProjectItems.sumOf { it.price }
            val dateStr = SimpleDateFormat("dd MMM, yyyy", Locale.getDefault()).format(Date())
            dao.insertQuote(Quote(clientName = name, totalCft = currentProjectItems.sumOf { it.netCft }, totalPrice = total, date = dateStr, itemsJson = Gson().toJson(currentProjectItems.toList())))
            currentProjectItems.clear()
        }
    }

    fun deleteQuote(quote: Quote) = viewModelScope.launch { dao.deleteQuote(quote) }
    fun addPortfolioProject(uri: String, title: String) = viewModelScope.launch {
        dao.insertPortfolioItem(PortfolioItem(imageUri = uri, title = title, date = "15/7/24"))
    }

    // PDF GENERATION LOGIC
    fun generatePdf(context: Context, quote: Quote) {
        val pdf = PdfDocument()
        val page = pdf.startPage(PdfDocument.PageInfo.Builder(595, 842, 1).create())
        val canvas = page.canvas
        val paint = Paint()

        paint.textSize = 24f; paint.isFakeBoldText = true
        canvas.drawText("CHROMAWOOD PREMIUM", 40f, 60f, paint)

        paint.textSize = 14f; paint.isFakeBoldText = false
        canvas.drawText("Client: ${quote.clientName}", 40f, 100f, paint)
        canvas.drawText("Date: ${quote.date}", 40f, 120f, paint)
        canvas.drawText("Total Price: ₹${quote.totalPrice.toInt()}", 40f, 150f, paint)

        pdf.finishPage(page)

        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "Quote_${quote.clientName}.pdf")
            put(MediaStore.MediaColumns.MIME_TYPE, "application/pdf")
        }
        val uri = context.contentResolver.insert(MediaStore.Files.getContentUri("external"), values)
        try {
            uri?.let { context.contentResolver.openOutputStream(it)?.use { out -> pdf.writeTo(out) } }
            Toast.makeText(context, "Saved to Downloads", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(context, "Error saving PDF", Toast.LENGTH_SHORT).show()
        } finally {
            pdf.close()
        }
    }

    // SHARE LOGIC
    fun shareQuote(context: Context, quote: Quote) {
        val shareText = """
            CHROMAWOOD ESTIMATE
            -------------------
            Client: ${quote.clientName}
            Date: ${quote.date}
            Total Volume: ${String.format("%.2f", quote.totalCft)} CFT
            Total Price: ₹${quote.totalPrice.toInt()}
            
            Thank you for choosing ChromaWood!
        """.trimIndent()

        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, shareText)
        }
        context.startActivity(Intent.createChooser(intent, "Share Quote via"))
    }
}

// --- MAIN ACTIVITY ---
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            KashtaKalaTheme {
                val vm: CalculatorViewModel = viewModel()
                var screen by remember { mutableStateOf("catalog") }
                var selectedD by remember { mutableStateOf<FurnitureDesign?>(null) }

                Scaffold(
                    bottomBar = {
                        NavigationBar {
                            NavigationBarItem(selected = screen == "calc", onClick = { screen = "calc" }, icon = { Icon(Icons.Default.Calculate, null) }, label = { Text("Estimate") })
                            NavigationBarItem(selected = screen == "catalog", onClick = { screen = "catalog" }, icon = { Icon(Icons.AutoMirrored.Filled.MenuBook, null) }, label = { Text("Catalog") })
                            NavigationBarItem(selected = screen == "portfolio", onClick = { screen = "portfolio" }, icon = { Icon(Icons.Default.PhotoLibrary, null) }, label = { Text("Gallery") })
                            NavigationBarItem(selected = screen == "history", onClick = { screen = "history" }, icon = { Icon(Icons.Default.History, null) }, label = { Text("Quotes") })
                        }
                    }
                ) { p ->
                    Box(Modifier.padding(p)) {
                        when (screen) {
                            "calc" -> CalcScreen(vm)
                            "catalog" -> if (selectedD == null) CatalogScreen { selectedD = it } else DetailScreen(selectedD!!, { selectedD = null }, { vm.autoFilledCft = selectedD!!.estimatedCft; screen = "calc"; selectedD = null })
                            "portfolio" -> PortfolioScreen(vm)
                            "history" -> HistoryScreen(vm)
                        }
                    }
                }
            }
        }
    }
}

// --- CATALOG SCREEN ---
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CatalogScreen(onSelect: (FurnitureDesign) -> Unit) {
    var searchQuery by remember { mutableStateOf("") }
    var selectedCat by remember { mutableStateOf("All") }
    val categories = listOf("All", "Bed", "Kitchen", "Wardrobe")

    val allDesigns = remember { listOf(
        FurnitureDesign("Royal King Bed", "Bed", R.drawable.bed_one, "Premium Teak.", 18.5),
        FurnitureDesign("Modern Queen Bed", "Bed", R.drawable.bed_two, "Minimalist.", 16.0),
        FurnitureDesign("Classic Carved Bed", "Bed", R.drawable.bed_three, "Detailed carving.", 19.2),
        FurnitureDesign("Compact Single Bed", "Bed", R.drawable.bed_four, "Space saver.", 12.5),
        FurnitureDesign("Grand Kitchen", "Kitchen", R.drawable.kitchen_one, "Full modular.", 45.0),
        FurnitureDesign("U-Shape Kitchen", "Kitchen", R.drawable.kitchen_two, "Efficient.", 38.0),
        FurnitureDesign("Island Kitchen", "Kitchen", R.drawable.kitchen_three, "Luxury.", 52.0),
        FurnitureDesign("Glossy Cabinets", "Kitchen", R.drawable.kitchen_four, "High-gloss.", 22.0),
        FurnitureDesign("Rustic Kitchen", "Kitchen", R.drawable.kitchen_five, "Natural.", 41.5),
        FurnitureDesign("Sliding Wardrobe", "Wardrobe", R.drawable.wardrobe_one, "Smooth.", 28.0),
        FurnitureDesign("3-Door Wardrobe", "Wardrobe", R.drawable.wardrobe_two, "Large storage.", 32.0),
        FurnitureDesign("Walk-in Closet", "Wardrobe", R.drawable.wardrobe_three, "Premium.", 65.0),
        FurnitureDesign("Corner Wardrobe", "Wardrobe", R.drawable.wardrobe_four, "Corner optimized.", 24.5),
        FurnitureDesign("Glass Wardrobe", "Wardrobe", R.drawable.wardrobe_five, "Tinted glass.", 30.0)
    ) }

    val filtered = allDesigns.filter { (selectedCat == "All" || it.category == selectedCat) && it.name.contains(searchQuery, true) }

    Column {
        AestheticLogo()
        OutlinedTextField(
            value = searchQuery, onValueChange = { searchQuery = it },
            placeholder = { Text("Search designs...") },
            leadingIcon = { Icon(Icons.Default.Search, null) },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            shape = RoundedCornerShape(25.dp)
        )
        LazyRow(contentPadding = PaddingValues(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(categories) { cat ->
                FilterChip(selected = selectedCat == cat, onClick = { selectedCat = cat }, label = { Text(cat) })
            }
        }
        LazyVerticalGrid(columns = GridCells.Fixed(2), contentPadding = PaddingValues(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items(filtered) { d ->
                Card(onClick = { onSelect(d) }, shape = RoundedCornerShape(16.dp)) {
                    Column {
                        Image(painter = painterResource(id = d.imageRes), contentDescription = null, Modifier.height(140.dp).fillMaxWidth(), contentScale = ContentScale.Crop)
                        Text(d.name, Modifier.padding(12.dp), fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    }
                }
            }
        }
    }
}

// --- GALLERY SCREEN ---
@Composable
fun PortfolioScreen(vm: CalculatorViewModel) {
    val items by vm.portfolioFlow.collectAsState(initial = emptyList())
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { it?.let { vm.addPortfolioProject(it.toString(), "Project") } }

    Column(Modifier.fillMaxSize().padding(16.dp)) {
        AestheticLogo()
        LazyVerticalGrid(columns = GridCells.Fixed(2), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
            items(items) { item -> Card { AsyncImage(model = item.imageUri, contentDescription = null, Modifier.height(140.dp).fillMaxWidth(), contentScale = ContentScale.Crop); Text(item.title, Modifier.padding(8.dp), fontWeight = FontWeight.Bold) } }
        }
        Button(onClick = { launcher.launch("image/*") }, Modifier.fillMaxWidth().padding(vertical = 4.dp), colors = ButtonDefaults.buttonColors(containerColor = WoodBrown)) { Icon(Icons.Default.AddPhotoAlternate, null); Spacer(Modifier.width(8.dp)); Text("ADD TO GALLERY") }
        Button(onClick = { context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:+910000000000"))) }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = ForestGreen)) { Icon(Icons.Default.Call, null); Spacer(Modifier.width(8.dp)); Text("CONTACT DESIGNER") }
    }
}

// --- ESTIMATE SCREEN ---
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CalcScreen(vm: CalculatorViewModel) {
    var showSave by remember { mutableStateOf(false) }; var name by remember { mutableStateOf("") }; var exp by remember { mutableStateOf(false) }
    if (showSave) AlertDialog(onDismissRequest = { showSave = false }, title = { Text("Save Quote") }, text = { OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Client Name") }) }, confirmButton = { Button(onClick = { vm.saveProject(name); showSave = false }) { Text("Save") } })
    Column(Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState())) {
        AestheticLogo()
        ExposedDropdownMenuBox(expanded = exp, onExpandedChange = { exp = !exp }) {
            OutlinedTextField(value = vm.selectedWoodType.name, onValueChange = {}, readOnly = true, label = { Text("Wood Type") }, modifier = Modifier.menuAnchor().fillMaxWidth())
            ExposedDropdownMenu(expanded = exp, onDismissRequest = { exp = false }) {
                vm.woodTypesFlow.collectAsState(initial = emptyList()).value.forEach { w -> DropdownMenuItem(text = { Text(w.name) }, onClick = { vm.onWoodTypeSelected(w); exp = false }) }
            }
        }
        if (vm.autoFilledCft == null) {
            OutlinedTextField(value = vm.length, onValueChange = { vm.length = it }, label = { Text("Length (ft)") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = vm.width, onValueChange = { vm.width = it }, label = { Text("Width (in)") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = vm.thickness, onValueChange = { vm.thickness = it }, label = { Text("Thickness (in)") }, modifier = Modifier.fillMaxWidth())
        } else {
            Card(colors = CardDefaults.cardColors(containerColor = ForestGreen.copy(0.1f)), modifier = Modifier.padding(vertical = 8.dp).fillMaxWidth()) { Text("Preset: ${vm.autoFilledCft} CFT", Modifier.padding(16.dp), color = ForestGreen, fontWeight = FontWeight.Bold) }
        }
        Button(onClick = { vm.addItem() }, Modifier.fillMaxWidth().padding(top = 12.dp)) { Text("ADD ITEM") }
        vm.currentProjectItems.forEach { i -> ListItem(headlineContent = { Text(i.woodName) }, trailingContent = { Text("₹${i.price.toInt()}") }) }
        if (vm.currentProjectItems.isNotEmpty()) Button(onClick = { showSave = true }, Modifier.fillMaxWidth().padding(top = 16.dp)) { Text("SAVE QUOTE") }
    }
}

// --- HISTORY SCREEN (UPDATED WITH SHARE) ---
@Composable
fun HistoryScreen(vm: CalculatorViewModel) {
    val quotes by vm.savedQuotesFlow.collectAsState(initial = emptyList())
    val context = LocalContext.current

    Column(Modifier.fillMaxSize().padding(16.dp)) {
        AestheticLogo()
        LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items(quotes) { q ->
                Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = SoftPurple.copy(0.4f))) {
                    Column(Modifier.padding(16.dp)) {
                        Text(q.clientName, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        Text("₹${q.totalPrice.toInt()} - ${q.date}", fontSize = 16.sp)

                        Row(Modifier.padding(top = 8.dp)) {
                            IconButton(onClick = { vm.generatePdf(context, q) }) {
                                Icon(Icons.Default.PictureAsPdf, contentDescription = "PDF", tint = WoodBrown)
                            }
                            // FIXED: Added the Share Button
                            IconButton(onClick = { vm.shareQuote(context, q) }) {
                                Icon(Icons.Default.Share, contentDescription = "Share", tint = ForestGreen)
                            }
                            Spacer(Modifier.weight(1f))
                            IconButton(onClick = { vm.deleteQuote(q) }) {
                                Icon(Icons.Default.Delete, contentDescription = "Delete", tint = Color.Red)
                            }
                        }
                    }
                }
            }
        }
    }
}

// --- DETAIL SCREEN ---
@Composable
fun DetailScreen(d: FurnitureDesign, onBack: () -> Unit, onUse: () -> Unit) {
    BackHandler(onBack = onBack)
    Column {
        Image(painter = painterResource(id = d.imageRes), contentDescription = null, Modifier.height(300.dp).fillMaxWidth(), contentScale = ContentScale.Crop)
        Column(Modifier.padding(16.dp)) {
            Text(d.name, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Text("Est: ${d.estimatedCft} CFT", color = ForestGreen, fontWeight = FontWeight.Bold)
            Button(onClick = onUse, Modifier.fillMaxWidth().padding(top = 24.dp)) { Text("START CALC") }
            OutlinedButton(onClick = onBack, Modifier.fillMaxWidth().padding(top = 8.dp)) { Text("BACK") }
        }
    }
}