package com.example.scan

import android.app.Application
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.UnknownHostException
import java.util.Locale
import java.util.UUID

// ============ نماذج ============
data class ProductRef(val id: Long, val name: String)

data class ScanLine(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val qty: String,
    val price: String,
    val pid: Long? = null,
    val pname: String? = null,
    val score: Double = 0.0
)

data class Confirmed(val productId: Long, val qty: Double, val price: Double)

data class ScanExtractionResult(
    val invoiceDate: String = "",
    val lines: List<ScanLine>
)

sealed interface ScanUi {
    object Idle : ScanUi
    object Loading : ScanUi
    data class Review(val lines: List<ScanLine>, val invoiceDate: String = "") : ScanUi
    data class Err(val msg: String) : ScanUi
}

// ============ المنطق ============
object Scanner {
    // نفس اسم الموديل والـ backend الموجودين في KasaAiManager (AiAssistant)
    const val MODEL = "gemini-3.8-flash"
    const val FALLBACK_MODEL = "gemini-3.5-flash-lite"
    private const val MAX = 1600
    private const val PROMPT = """
اقرأ صورة تقرير مبيعات/فاتورة (عربي أو إنجليزي أو فرنسي، مطبوع أو بخط اليد).
رجّع JSON object فقط بالشكل التالي:
{"invoiceDate":"تاريخ الفاتورة إن وجد أو \"\"","items":[{"name":"اسم الصنف","qty":"الكمية","price":"سعر الوحدة"}]}
- حوّل الأرقام العربية لإنجليزية.
- لو الإجمالي فقط موجود: سعر الوحدة = الإجمالي ÷ الكمية.
- متضيفش صفوف الإجمالي/الخصم/الضريبة.
- القيمة غير الواضحة اكتبها "" ولا تخمّن.
"""

    private val model by lazy {
        Firebase.ai.generativeModel(
            modelName = MODEL,
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.LOW }
                responseMimeType = "application/json"
                temperature = 0f
                maxOutputTokens = 4096
            }
        )
    }

    private val fallbackModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FALLBACK_MODEL,
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.MINIMAL }
                responseMimeType = "application/json"
                temperature = 0f
                maxOutputTokens = 4096
            }
        )
    }

    private fun isTransientError(t: Throwable): Boolean {
        if (t is TimeoutCancellationException) return true
        val m = (t.message ?: "").lowercase()
        val authOrAppCheck = m.contains("403") || m.contains("401") || m.contains("appcheck") || m.contains("app check")
        if (authOrAppCheck) return false
        return m.contains("429") || m.contains("503") || m.contains("500") || m.contains("504") || m.contains("timeout")
    }

    suspend fun load(ctx: Context, uri: Uri): Bitmap = withContext(Dispatchers.IO) {
        val r = ctx.contentResolver
        val b = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        r.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, b) }
        if (b.outWidth <= 0) error("تعذر قراءة الصورة")
        var s = 1
        while (maxOf(b.outWidth, b.outHeight) / s > MAX * 2) s *= 2
        val raw = r.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = s })
        } ?: error("تعذر فتح الصورة")
        val rot = try {
            r.openInputStream(uri)?.use {
                when (ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)) {
                    6 -> 90f; 3 -> 180f; 8 -> 270f; else -> 0f
                }
            } ?: 0f
        } catch (e: Exception) {
            0f
        }
        val k = MAX.toFloat() / maxOf(raw.width, raw.height)
        val m = Matrix().apply { if (k < 1f) postScale(k, k); if (rot != 0f) postRotate(rot) }
        Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true)
    }

    suspend fun extractWithMetadata(bmp: Bitmap, products: List<ProductRef>): ScanExtractionResult {
        val res = try {
            withTimeout(25_000L) {
                model.generateContent(content { image(bmp); text(PROMPT) })
            }
        } catch (t: Throwable) {
            currentCoroutineContext().ensureActive()
            if (isTransientError(t)) {
                withTimeout(35_000L) {
                    fallbackModel.generateContent(content { image(bmp); text(PROMPT) })
                }
            } else {
                throw t
            }
        }
        val rawText = (res.text ?: "").trim()
        return parseExtractionResponse(rawText, products)
    }

    fun parseExtractionResponse(rawText: String, products: List<ProductRef>): ScanExtractionResult {
        val txt = rawText.trim()
            .removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        if (txt.isEmpty()) return ScanExtractionResult(lines = emptyList())
        return if (txt.startsWith("{")) {
            val obj = JSONObject(txt)
            val date = obj.optString("invoiceDate", "").trim()
            val arr = obj.optJSONArray("items") ?: JSONArray()
            ScanExtractionResult(invoiceDate = date, lines = matchItems(arr, products))
        } else {
            val arr = JSONArray(txt)
            ScanExtractionResult(invoiceDate = "", lines = matchItems(arr, products))
        }
    }

    suspend fun extract(bmp: Bitmap, products: List<ProductRef>): List<ScanLine> {
        return extractWithMetadata(bmp, products).lines
    }

    fun matchItems(arr: JSONArray, products: List<ProductRef>): List<ScanLine> {
        val prods = products.map { it to norm(it.name) }
        val out = ArrayList<ScanLine>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val name = o.optString("name", "").trim()
            if (name.isEmpty()) continue
            val n = norm(name)
            var best: ProductRef? = null
            var bs = 0.0
            for ((p, pn) in prods) {
                val s = sim(n, pn)
                if (s > bs) {
                    bs = s
                    best = p
                }
            }
            val ok = best != null && bs >= 0.6
            val matchedProduct = if (ok) best else null
            out += ScanLine(
                name = name,
                qty = digits(o.optString("qty", "")),
                price = digits(o.optString("price", "")),
                pid = matchedProduct?.id,
                pname = matchedProduct?.name,
                score = if (ok) bs else 0.0
            )
        }
        return out
    }

    fun digits(s: String) = buildString {
        for (c in s) append(if (c in '٠'..'٩') '0' + (c - '٠') else c)
    }

    fun num(s: String): Double? {
        val clean = digits(s).trim().replace('٫', '.').replace("٬", "").replace("،", "").replace(" ", "")
        if (clean.isEmpty()) return null
        val hasDot = clean.contains('.')
        val hasComma = clean.contains(',')
        val normalized = when {
            hasDot && hasComma -> {
                if (clean.lastIndexOf('.') > clean.lastIndexOf(',')) {
                    clean.replace(",", "")
                } else {
                    clean.replace(".", "").replace(',', '.')
                }
            }
            hasComma -> {
                val commaIndex = clean.lastIndexOf(',')
                val digitsAfter = clean.length - 1 - commaIndex
                if (digitsAfter in 1..2 && clean.indexOf(',') == commaIndex) {
                    clean.replace(',', '.')
                } else if (digitsAfter == 3 && clean.indexOf(',') == commaIndex && commaIndex <= 3) {
                    clean.replace(",", "")
                } else {
                    clean.replace(',', '.')
                }
            }
            else -> clean
        }
        return normalized.toDoubleOrNull()
    }

    fun norm(s: String): String {
        val sb = StringBuilder()
        for (c in s.lowercase()) when (c) {
            in '\u064B'..'\u065F', '\u0640', '\u0670' -> {}
            'أ', 'إ', 'آ' -> sb.append('ا')
            'ى' -> sb.append('ي')
            'ة' -> sb.append('ه')
            in '٠'..'٩' -> sb.append('0' + (c - '٠'))
            else -> sb.append(c)
        }
        return sb.toString().replace(Regex("[^\\p{L}\\p{N} ]"), " ").replace(Regex("\\s+"), " ").trim()
    }

    private fun sim(a: String, b: String): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        if (a == b) return 1.0
        val c = if (minOf(a.length, b.length) >= 3 && (a.contains(b) || b.contains(a))) 0.88 else 0.0
        val ta = a.split(" ").toSet()
        val tb = b.split(" ").toSet()
        val j = ta.intersect(tb).size.toDouble() / ta.union(tb).size
        var prev = IntArray(b.length + 1) { it }
        var cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = i
            for (k in 1..b.length) {
                cur[k] = minOf(
                    cur[k - 1] + 1,
                    prev[k] + 1,
                    prev[k - 1] + if (a[i - 1] == b[k - 1]) 0 else 1
                )
            }
            val t = prev
            prev = cur
            cur = t
        }
        return maxOf(c, j, 1.0 - prev[b.length].toDouble() / maxOf(a.length, b.length))
    }

    fun buildShareSummary(lines: List<ScanLine>): String {
        if (lines.isEmpty()) return ""
        val sb = StringBuilder("KASA NOVA · تقرير الأصناف المحددة\n")
        sb.append("--------------------------------\n")
        var total = 0.0
        lines.forEachIndexed { idx, line ->
            val q = num(line.qty) ?: 0.0
            val p = num(line.price) ?: 0.0
            val sub = q * p
            total += sub
            val label = line.pname?.takeIf { it.isNotBlank() } ?: line.name
            sb.append("${idx + 1}. $label | الكمية: ${line.qty} | السعر: $${line.price} | المجموع: $${String.format(Locale.US, "%.2f", sub)}\n")
        }
        sb.append("--------------------------------\n")
        sb.append("الإجمالي (${lines.size} صنف): $${String.format(Locale.US, "%.2f", total)}")
        return sb.toString()
    }
}

// ============ ViewModel ============
class ScanVM(app: Application) : AndroidViewModel(app) {
    var ui by mutableStateOf<ScanUi>(ScanUi.Idle)
        private set

    var selectedIds by mutableStateOf<Set<String>>(emptySet())
        private set

    fun toggleSelect(id: String) {
        selectedIds = if (id in selectedIds) selectedIds - id else selectedIds + id
    }

    fun selectAll() {
        val s = ui as? ScanUi.Review ?: return
        selectedIds = s.lines.map { it.id }.toSet()
    }

    fun clearSelection() {
        selectedIds = emptySet()
    }

    fun batchEdit(ids: Set<String>, newQty: String?, newPrice: String?) {
        val s = ui as? ScanUi.Review ?: return
        ui = s.copy(
            lines = s.lines.map { line ->
                if (line.id in ids) {
                    val updatedQty = if (!newQty.isNullOrBlank()) Scanner.digits(newQty.trim()) else line.qty
                    val updatedPrice = if (!newPrice.isNullOrBlank()) Scanner.digits(newPrice.trim()) else line.price
                    line.copy(qty = updatedQty, price = updatedPrice)
                } else {
                    line
                }
            }
        )
        clearSelection()
    }

    fun batchAssignProduct(ids: Set<String>, product: ProductRef) {
        val s = ui as? ScanUi.Review ?: return
        ui = s.copy(
            lines = s.lines.map { line ->
                if (line.id in ids) {
                    line.copy(pid = product.id, pname = product.name, score = 1.0)
                } else {
                    line
                }
            }
        )
        clearSelection()
    }

    fun batchRemove(ids: Set<String>) {
        val s = ui as? ScanUi.Review ?: return
        ui = s.copy(lines = s.lines.filterNot { it.id in ids })
        clearSelection()
    }

    fun process(uri: Uri, products: List<ProductRef>) {
        if (ui is ScanUi.Loading) return
        ui = ScanUi.Loading
        clearSelection()
        viewModelScope.launch {
            ui = try {
                val bmp = Scanner.load(getApplication(), uri)
                val extracted = Scanner.extractWithMetadata(bmp, products)
                if (extracted.lines.isEmpty()) {
                    ScanUi.Err("مفيش أصناف اتقرت، جرّب صورة أوضح")
                } else {
                    ScanUi.Review(extracted.lines, invoiceDate = extracted.invoiceDate)
                }
            } catch (e: CancellationException) {
                if (e is TimeoutCancellationException) {
                    ScanUi.Err("انتهت مهلة الاتصال بالذكاء الاصطناعي، يرجى المحاولة مرة أخرى")
                } else {
                    throw e
                }
            } catch (e: UnknownHostException) {
                ScanUi.Err("مفيش اتصال بالإنترنت")
            } catch (e: OutOfMemoryError) {
                ScanUi.Err("الصورة كبيرة جداً")
            } catch (e: Exception) {
                com.example.core.AppErrorLogger.logNonFatal("ScanReport", "Invoice scan failed", e)
                ScanUi.Err(e.message ?: "حصل خطأ غير متوقع")
            }
        }
    }

    fun edit(id: String, f: (ScanLine) -> ScanLine) {
        val s = ui as? ScanUi.Review ?: return
        ui = s.copy(lines = s.lines.map { if (it.id == id) f(it) else it })
    }

    fun remove(id: String) {
        val s = ui as? ScanUi.Review ?: return
        if (id in selectedIds) selectedIds = selectedIds - id
        ui = s.copy(lines = s.lines.filterNot { it.id == id })
    }

    fun reset() {
        clearSelection()
        ui = ScanUi.Idle
    }
}

// ============ الواجهة ============
private fun ScanLine.confirmed(): Confirmed? {
    val p = pid ?: return null
    val q = Scanner.num(qty) ?: return null
    val pr = Scanner.num(price) ?: return null
    return if (q > 0 && pr >= 0) Confirmed(p, q, pr) else null
}

@Composable
fun ScanReportScreen(
    products: List<ProductRef>,
    onConfirm: (List<Confirmed>) -> Unit,
    onBack: () -> Unit,
    vm: ScanVM = viewModel()
) {
    val ctx = LocalContext.current
    var pending by rememberSaveable { mutableStateOf<String?>(null) }
    var showBatchEditDialog by remember { mutableStateOf(false) }
    var showBatchProductDialog by remember { mutableStateOf(false) }

    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        pending?.let { if (ok) vm.process(Uri.parse(it), products) }
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { u ->
        if (u != null) vm.process(u, products)
    }

    fun shoot() {
        val f = File(File(ctx.cacheDir, "images").apply { mkdirs() }, "report_${System.currentTimeMillis()}.jpg")
        val u = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", f)
        pending = u.toString()
        camera.launch(u)
    }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp)
                .testTag("scan_report_screen")
        ) {
            // Header Bar
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(40.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Filled.DocumentScanner,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "تصوير ومسح تقرير المبيعات",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "مدعوم بنموذج الذكاء الاصطناعي Gemini 3.8 Flash",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                TextButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("scan_back_button")
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("رجوع")
                }
            }

            when (val s = vm.ui) {
                ScanUi.Idle -> {
                    val scrollState = rememberScrollState()
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(scrollState)
                            .padding(vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        // Hero Guidance Card
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                            ),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = "تحويل الفواتير الورقية إلى مبيعات رقمية فوراً",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                GuidanceItem(
                                    icon = Icons.Filled.CameraAlt,
                                    text = "صوّر فاتورة أو تقرير مبيعات بإضاءة جيدة"
                                )
                                GuidanceItem(
                                    icon = Icons.Filled.Lightbulb,
                                    text = "استخراج ذكي لأسماء الأصناف والكميات والأسعار"
                                )
                                GuidanceItem(
                                    icon = Icons.Filled.Inventory2,
                                    text = "مطابقة فورية مع أصناف المخزن ومراجعة وتعديل جماعي"
                                )
                            }
                        }

                        // Buttons
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = { shoot() },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(52.dp)
                                    .testTag("scan_camera_button"),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Filled.CameraAlt, contentDescription = null)
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    "📷  فتح الكاميرا وتصوير التقرير",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            OutlinedButton(
                                onClick = {
                                    gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(52.dp)
                                    .testTag("scan_gallery_button"),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Filled.PhotoLibrary, contentDescription = null)
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    "اختيار صورة من المعرض",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }

                            Text(
                                text = "💡 نصيحة: تأكد من وضوح الصورة وتجنب الظلال والانعكاسات للحصول على أفضل دقة.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 2.dp)
                            )
                        }
                    }
                }

                ScanUi.Loading -> {
                    Box(Modifier.fillMaxSize(), Alignment.Center) {
                        Card(
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth(0.9f)
                        ) {
                            Column(
                                modifier = Modifier.padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                CircularProgressIndicator(strokeWidth = 3.5.dp)
                                Text(
                                    text = "جاري قراءة وتحليل التقرير...",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "يقوم نموذج Gemini 3.8 Flash بقراءة بنود الفاتورة ومطابقتها مع قائمة المنتجات.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                is ScanUi.Err -> {
                    Box(Modifier.fillMaxSize(), Alignment.Center) {
                        Card(
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.3f)
                            ),
                            modifier = Modifier.fillMaxWidth(0.9f)
                        ) {
                            Column(
                                modifier = Modifier.padding(20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.ErrorOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(48.dp)
                                )
                                Text(
                                    text = s.msg,
                                    color = MaterialTheme.colorScheme.error,
                                    fontWeight = FontWeight.SemiBold,
                                    style = MaterialTheme.typography.bodyLarge
                                )
                                Spacer(Modifier.height(4.dp))
                                Button(
                                    onClick = { vm.reset() },
                                    modifier = Modifier.testTag("scan_retry_button")
                                ) {
                                    Icon(Icons.Filled.Refresh, contentDescription = null)
                                    Spacer(Modifier.width(8.dp))
                                    Text("إعادة المحاولة")
                                }
                            }
                        }
                    }
                }

                is ScanUi.Review -> {
                    val conf = s.lines.map { it.confirmed() }
                    val valid = s.lines.isNotEmpty() && conf.all { it != null }
                    val totalSum = conf.filterNotNull().sumOf { it.qty * it.price }
                    val allSelected = s.lines.isNotEmpty() && vm.selectedIds.size == s.lines.size

                    // Top Summary Metrics Card
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                        ),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Column(modifier = Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (s.invoiceDate.isNotBlank()) {
                                Text(
                                    text = "تاريخ الفاتورة المكتشف: ${s.invoiceDate}",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceAround,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                MetricItem(label = "عدد البنود", value = "${s.lines.size}")
                                MetricItem(
                                    label = "المطابق",
                                    value = "${conf.count { it != null }}",
                                    color = MaterialTheme.colorScheme.secondary
                                )
                                if (conf.any { it == null }) {
                                    MetricItem(
                                        label = "يحتاج مراجعة",
                                        value = "${conf.count { it == null }}",
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                                MetricItem(
                                    label = "الإجمالي التقديري",
                                    value = "$${String.format(Locale.US, "%.2f", totalSum)}",
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(8.dp))

                    // Multi-select & Batch Actions Bar
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = if (vm.selectedIds.isNotEmpty())
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                            else MaterialTheme.colorScheme.surface
                        ),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(
                            1.dp,
                            if (vm.selectedIds.isNotEmpty()) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.outlineVariant
                        )
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = allSelected,
                                    onCheckedChange = { checked ->
                                        if (checked) vm.selectAll() else vm.clearSelection()
                                    },
                                    modifier = Modifier.testTag("scan_select_all_checkbox")
                                )
                                Text(
                                    text = if (vm.selectedIds.isNotEmpty())
                                        "تم تحديد ${vm.selectedIds.size} من أصل ${s.lines.size}"
                                    else "تحديد الكل للتعديل والمشاركة الجماعية",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (vm.selectedIds.isNotEmpty()) FontWeight.Bold else FontWeight.Normal,
                                    modifier = Modifier.weight(1f)
                                )
                            }

                            if (vm.selectedIds.isNotEmpty()) {
                                val selectedLines = s.lines.filter { it.id in vm.selectedIds }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    FilledTonalButton(
                                        onClick = { showBatchEditDialog = true },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        modifier = Modifier.testTag("batch_edit_open_button")
                                    ) {
                                        Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("تعديل", fontSize = 13.sp)
                                    }

                                    FilledTonalButton(
                                        onClick = { showBatchProductDialog = true },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        modifier = Modifier.testTag("batch_product_open_button")
                                    ) {
                                        Icon(Icons.Filled.Inventory2, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("ربط", fontSize = 13.sp)
                                    }

                                    FilledTonalButton(
                                        onClick = {
                                            val text = Scanner.buildShareSummary(selectedLines)
                                            if (text.isNotBlank()) {
                                                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                                    type = "text/plain"
                                                    putExtra(Intent.EXTRA_SUBJECT, "تقرير أصناف KASA NOVA")
                                                    putExtra(Intent.EXTRA_TEXT, text)
                                                }
                                                runCatching {
                                                    ctx.startActivity(Intent.createChooser(sendIntent, "مشاركة الأصناف المحددة"))
                                                }
                                            }
                                        },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        modifier = Modifier.testTag("batch_share_button")
                                    ) {
                                        Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("مشاركة", fontSize = 13.sp)
                                    }

                                    Spacer(Modifier.weight(1f))

                                    IconButton(
                                        onClick = { vm.batchRemove(vm.selectedIds) },
                                        modifier = Modifier.testTag("batch_delete_button")
                                    ) {
                                        Icon(
                                            Icons.Filled.DeleteOutline,
                                            contentDescription = "حذف المحدد",
                                            tint = MaterialTheme.colorScheme.error
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(8.dp))

                    // Lazy List of lines
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        itemsIndexed(s.lines, key = { _, it -> it.id }) { index, line ->
                            LineCard(
                                index = index,
                                line = line,
                                isSelected = line.id in vm.selectedIds,
                                onToggleSelect = { vm.toggleSelect(line.id) },
                                products = products,
                                vm = vm
                            )
                        }
                    }

                    if (!valid) {
                        Text(
                            text = if (s.lines.isEmpty()) "مفيش أصناف للقراءة"
                            else "${conf.count { it == null }} صنف بحاجة لتحديد المنتج أو تصحيح الكمية والسعر قبل المتابعة",
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(vertical = 4.dp)
                        )
                    }

                    Spacer(Modifier.height(6.dp))

                    // Bottom Action Bar
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { vm.reset() },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text("تصوير تقرير آخر")
                        }
                        Button(
                            onClick = { onConfirm(conf.filterNotNull()) },
                            enabled = valid,
                            modifier = Modifier
                                .weight(2f)
                                .testTag("scan_confirm_button"),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text("تأكيد وتسجيل (${s.lines.size}) صنف")
                        }
                    }
                }
            }
        }

        // Dialogs
        if (showBatchEditDialog && vm.selectedIds.isNotEmpty()) {
            BatchEditDialog(
                selectedCount = vm.selectedIds.size,
                onDismiss = { showBatchEditDialog = false },
                onApply = { newQty, newPrice ->
                    vm.batchEdit(vm.selectedIds, newQty, newPrice)
                    showBatchEditDialog = false
                }
            )
        }

        if (showBatchProductDialog && vm.selectedIds.isNotEmpty()) {
            BatchProductDialog(
                selectedCount = vm.selectedIds.size,
                products = products,
                onDismiss = { showBatchProductDialog = false },
                onSelect = { product ->
                    vm.batchAssignProduct(vm.selectedIds, product)
                    showBatchProductDialog = false
                }
            )
        }
    }
}

@Composable
private fun GuidanceItem(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Surface(
            shape = RoundedCornerShape(6.dp),
            color = MaterialTheme.colorScheme.primaryContainer,
            modifier = Modifier.size(28.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun MetricItem(label: String, value: String, color: Color = Color.Unspecified) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Bold,
            color = if (color == Color.Unspecified) MaterialTheme.colorScheme.onSurface else color
        )
    }
}

@Composable
private fun LineCard(
    index: Int,
    line: ScanLine,
    isSelected: Boolean,
    onToggleSelect: () -> Unit,
    products: List<ProductRef>,
    vm: ScanVM
) {
    var picking by remember { mutableStateOf(false) }
    val kb = KeyboardOptions(keyboardType = KeyboardType.Decimal)

    val isMatched = line.pid != null && line.score >= 0.85
    val isPartialMatch = line.pid != null && line.score < 0.85
    val isUnmatched = line.pid == null

    val qtyNum = Scanner.num(line.qty) ?: 0.0
    val priceNum = Scanner.num(line.price) ?: 0.0
    val lineSubtotal = qtyNum * priceNum

    val cardBorderColor = when {
        isSelected -> MaterialTheme.colorScheme.primary
        isUnmatched -> MaterialTheme.colorScheme.error.copy(alpha = 0.5f)
        isPartialMatch -> MaterialTheme.colorScheme.tertiary.copy(alpha = 0.5f)
        else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = if (isSelected) 2.dp else 1.dp,
                color = cardBorderColor,
                shape = RoundedCornerShape(12.dp)
            )
            .testTag("scan_line_card_${line.id}"),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.15f)
            else MaterialTheme.colorScheme.surface
        )
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Header row with checkbox, index, status badge, and delete
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Checkbox(
                    checked = isSelected,
                    onCheckedChange = { onToggleSelect() },
                    modifier = Modifier.testTag("scan_line_checkbox_${line.id}")
                )
                Text(
                    text = "#${index + 1}",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                // Status chip
                when {
                    isMatched -> {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer
                        ) {
                            Text(
                                "✓ مطابق للمخزن",
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    isPartialMatch -> {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.tertiaryContainer
                        ) {
                            Text(
                                "⚠ مراجعة الربط",
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    else -> {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.errorContainer
                        ) {
                            Text(
                                "✕ غير مربوط",
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }

                Spacer(Modifier.weight(1f))

                IconButton(
                    onClick = { vm.remove(line.id) },
                    modifier = Modifier.testTag("scan_line_delete_${line.id}")
                ) {
                    Icon(
                        imageVector = Icons.Filled.DeleteOutline,
                        contentDescription = "حذف الصنف",
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }

            // Name in report field
            OutlinedTextField(
                value = line.name,
                onValueChange = { v -> vm.edit(line.id) { it.copy(name = v) } },
                label = { Text("اسم الصنف في الفاتورة") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("scan_line_name_${line.id}")
            )

            // Qty, Price, and Line Subtotal
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = line.qty,
                    onValueChange = { v -> vm.edit(line.id) { it.copy(qty = v) } },
                    label = { Text("الكمية") },
                    isError = (Scanner.num(line.qty) ?: 0.0) <= 0,
                    singleLine = true,
                    keyboardOptions = kb,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("scan_line_qty_${line.id}")
                )
                OutlinedTextField(
                    value = line.price,
                    onValueChange = { v -> vm.edit(line.id) { it.copy(price = v) } },
                    label = { Text("السعر ($)") },
                    isError = (Scanner.num(line.price) ?: -1.0) < 0,
                    singleLine = true,
                    keyboardOptions = kb,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("scan_line_price_${line.id}")
                )
                // Subtotal badge
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f),
                    modifier = Modifier.padding(top = 6.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = "المجموع",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        Text(
                            text = "$${String.format(Locale.US, "%.2f", lineSubtotal)}",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }
            }

            // Product selection button
            OutlinedButton(
                onClick = { picking = true },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("scan_line_product_${line.id}"),
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = if (line.pid == null) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.primary
                ),
                shape = RoundedCornerShape(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Inventory2,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = line.pname ?: "⚠ اختر المنتج من المخزن يدوياً",
                    fontWeight = if (line.pid != null) FontWeight.Medium else FontWeight.Bold
                )
            }
        }
    }

    if (picking) {
        var q by remember { mutableStateOf("") }
        val list = remember(q, products) {
            val n = Scanner.norm(q)
            if (n.isEmpty()) products else products.filter { Scanner.norm(it.name).contains(n) }
        }
        AlertDialog(
            onDismissRequest = { picking = false },
            title = { Text("اختر المنتج من المخزن") },
            confirmButton = {
                TextButton(onClick = { picking = false }) { Text("إلغاء") }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = q,
                        onValueChange = { q = it },
                        label = { Text("بحث عن منتج") },
                        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("scan_product_search_input")
                    )
                    LazyColumn(Modifier.heightIn(max = 320.dp)) {
                        items(list, key = { it.id }) { p ->
                            Text(
                                text = p.name,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        vm.edit(line.id) { it.copy(pid = p.id, pname = p.name, score = 1.0) }
                                        picking = false
                                    }
                                    .padding(12.dp)
                            )
                            HorizontalDivider()
                        }
                    }
                }
            }
        )
    }
}

@Composable
private fun BatchEditDialog(
    selectedCount: Int,
    onDismiss: () -> Unit,
    onApply: (newQty: String?, newPrice: String?) -> Unit
) {
    var updateQty by remember { mutableStateOf(false) }
    var qtyValue by remember { mutableStateOf("") }
    var updatePrice by remember { mutableStateOf(false) }
    var priceValue by remember { mutableStateOf("") }
    val kb = KeyboardOptions(keyboardType = KeyboardType.Decimal)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Tune, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text("تعديل جماعي ($selectedCount صنف)")
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "حدد التعديلات المراد تطبيقها على الأصناف المحددة معاً:",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                // Quantity section
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = if (updateQty) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f)
                        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { updateQty = !updateQty }
                        ) {
                            Checkbox(
                                checked = updateQty,
                                onCheckedChange = { updateQty = it },
                                modifier = Modifier.testTag("batch_qty_checkbox")
                            )
                            Text(
                                "تحديث الكمية للأصناف المحددة",
                                fontWeight = FontWeight.SemiBold,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                        if (updateQty) {
                            OutlinedTextField(
                                value = qtyValue,
                                onValueChange = { qtyValue = it },
                                label = { Text("الكمية الجديدة") },
                                placeholder = { Text("مثال: 1 أو 5") },
                                singleLine = true,
                                keyboardOptions = kb,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("batch_qty_input")
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf("1", "2", "5", "10", "12").forEach { q ->
                                    AssistChip(
                                        onClick = { qtyValue = q },
                                        label = { Text(q) }
                                    )
                                }
                            }
                        }
                    }
                }

                // Price section
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = if (updatePrice) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f)
                        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { updatePrice = !updatePrice }
                        ) {
                            Checkbox(
                                checked = updatePrice,
                                onCheckedChange = { updatePrice = it },
                                modifier = Modifier.testTag("batch_price_checkbox")
                            )
                            Text(
                                "تحديث السعر للأصناف المحددة",
                                fontWeight = FontWeight.SemiBold,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                        if (updatePrice) {
                            OutlinedTextField(
                                value = priceValue,
                                onValueChange = { priceValue = it },
                                label = { Text("السعر الجديد ($)") },
                                placeholder = { Text("مثال: 15.00") },
                                singleLine = true,
                                keyboardOptions = kb,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("batch_price_input")
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf("5", "10", "25", "50", "100").forEach { p ->
                                    AssistChip(
                                        onClick = { priceValue = p },
                                        label = { Text("$$p") }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onApply(
                        if (updateQty) qtyValue else null,
                        if (updatePrice) priceValue else null
                    )
                },
                enabled = (updateQty && qtyValue.isNotBlank()) || (updatePrice && priceValue.isNotBlank()),
                modifier = Modifier.testTag("batch_apply_button")
            ) {
                Text("تطبيق التعديلات")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("batch_cancel_button")
            ) {
                Text("إلغاء")
            }
        }
    )
}

@Composable
private fun BatchProductDialog(
    selectedCount: Int,
    products: List<ProductRef>,
    onDismiss: () -> Unit,
    onSelect: (ProductRef) -> Unit
) {
    var q by remember { mutableStateOf("") }
    val list = remember(q, products) {
        val n = Scanner.norm(q)
        if (n.isEmpty()) products else products.filter { Scanner.norm(it.name).contains(n) }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Inventory2, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text("ربط $selectedCount صنف بمنتج واحد")
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.testTag("batch_product_cancel_button")) {
                Text("إلغاء")
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = q,
                    onValueChange = { q = it },
                    label = { Text("بحث في المنتجات") },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("batch_product_search_input")
                )
                LazyColumn(Modifier.heightIn(max = 300.dp)) {
                    items(list, key = { it.id }) { p ->
                        Text(
                            text = p.name,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelect(p) }
                                .padding(12.dp),
                            style = MaterialTheme.typography.bodyLarge
                        )
                        HorizontalDivider()
                    }
                }
            }
        }
    )
}
