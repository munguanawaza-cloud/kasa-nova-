package com.example.scan

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import java.io.File
import java.net.UnknownHostException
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

sealed interface ScanUi {
    object Idle : ScanUi
    object Loading : ScanUi
    data class Review(val lines: List<ScanLine>) : ScanUi
    data class Err(val msg: String) : ScanUi
}

// ============ المنطق ============
object Scanner {
    // نفس اسم الموديل والـ backend الموجودين في KasaAiManager (AiAssistant)
    const val MODEL = "gemini-3.8-flash"
    private const val MAX = 1600
    private const val PROMPT = """
اقرأ صورة تقرير مبيعات/فاتورة (عربي أو إنجليزي، مطبوع أو بخط اليد).
رجّع JSON array فقط: [{"name":"اسم الصنف","qty":"الكمية","price":"سعر الوحدة"}]
- حوّل الأرقام العربية لإنجليزية.
- لو الإجمالي فقط موجود: سعر الوحدة = الإجمالي ÷ الكمية.
- متضيفش صفوف الإجمالي/الخصم/الضريبة.
- القيمة غير الواضحة اكتبها "" ولا تخمّن.
"""

    private val model by lazy {
        Firebase.ai.generativeModel(
            modelName = MODEL,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                temperature = 0f
            }
        )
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

    suspend fun extract(bmp: Bitmap, products: List<ProductRef>): List<ScanLine> {
        val res = withTimeoutOrNull(60_000) {
            model.generateContent(content { image(bmp); text(PROMPT) })
        } ?: error("انتهت مهلة الاتصال، حاول تاني")
        val txt = (res.text ?: "[]").trim()
            .removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        val arr = JSONArray(txt)
        return matchItems(arr, products)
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
            out += ScanLine(
                name = name,
                qty = digits(o.optString("qty", "")),
                price = digits(o.optString("price", "")),
                pid = if (ok) best!!.id else null,
                pname = if (ok) best!!.name else null,
                score = if (ok) bs else 0.0
            )
        }
        return out
    }

    fun digits(s: String) = buildString {
        for (c in s) append(if (c in '٠'..'٩') '0' + (c - '٠') else c)
    }

    fun num(s: String): Double? =
        digits(s).trim().replace('٫', '.').replace("٬", "").replace("،", "").replace(",", "").toDoubleOrNull()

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
}

// ============ ViewModel ============
class ScanVM(app: Application) : AndroidViewModel(app) {
    var ui by mutableStateOf<ScanUi>(ScanUi.Idle)
        private set

    fun process(uri: Uri, products: List<ProductRef>) {
        if (ui is ScanUi.Loading) return
        ui = ScanUi.Loading
        viewModelScope.launch {
            ui = try {
                val bmp = Scanner.load(getApplication(), uri)
                val lines = Scanner.extract(bmp, products)
                if (lines.isEmpty()) ScanUi.Err("مفيش أصناف اتقرت، جرّب صورة أوضح") else ScanUi.Review(lines)
            } catch (e: CancellationException) {
                throw e
            } catch (e: UnknownHostException) {
                ScanUi.Err("مفيش اتصال بالإنترنت")
            } catch (e: OutOfMemoryError) {
                ScanUi.Err("الصورة كبيرة جداً")
            } catch (e: Exception) {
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
        ui = s.copy(lines = s.lines.filterNot { it.id == id })
    }

    fun reset() {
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
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("تصوير تقرير", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                TextButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("scan_back_button")
                ) {
                    Text("رجوع")
                }
            }
            when (val s = vm.ui) {
                ScanUi.Idle -> Column(
                    Modifier.fillMaxSize(),
                    Arrangement.Center,
                    Alignment.CenterHorizontally
                ) {
                    Text("صوّر التقرير وهيتوزع على المنتجات تلقائياً")
                    Spacer(Modifier.height(20.dp))
                    Button(
                        onClick = { shoot() },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("scan_camera_button")
                    ) {
                        Text("📷  فتح الكاميرا")
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("scan_gallery_button")
                    ) {
                        Text("اختيار من المعرض")
                    }
                }

                ScanUi.Loading -> Box(Modifier.fillMaxSize(), Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator()
                        Spacer(Modifier.height(12.dp))
                        Text("جاري قراءة التقرير...")
                    }
                }

                is ScanUi.Err -> Box(Modifier.fillMaxSize(), Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(s.msg, color = MaterialTheme.colorScheme.error)
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = { vm.reset() }) { Text("حاول تاني") }
                    }
                }

                is ScanUi.Review -> {
                    val conf = s.lines.map { it.confirmed() }
                    val valid = s.lines.isNotEmpty() && conf.all { it != null }
                    LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(s.lines, key = { it.id }) { LineCard(it, products, vm) }
                    }
                    if (!valid) {
                        Text(
                            if (s.lines.isEmpty()) "مفيش أصناف" else "${conf.count { it == null }} صنف محتاج مراجعة",
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { vm.reset() }, modifier = Modifier.weight(1f)) {
                            Text("تصوير تاني")
                        }
                        Button(
                            onClick = { onConfirm(conf.filterNotNull()) },
                            enabled = valid,
                            modifier = Modifier
                                .weight(2f)
                                .testTag("scan_confirm_button")
                        ) {
                            Text("تأكيد وتسجيل (${s.lines.size})")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LineCard(line: ScanLine, products: List<ProductRef>, vm: ScanVM) {
    var picking by remember { mutableStateOf(false) }
    val kb = KeyboardOptions(keyboardType = KeyboardType.Decimal)
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    line.name,
                    { v -> vm.edit(line.id) { it.copy(name = v) } },
                    label = { Text("الاسم في التقرير") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = { vm.remove(line.id) }) {
                    Icon(Icons.Default.Delete, "حذف")
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    line.qty,
                    { v -> vm.edit(line.id) { it.copy(qty = v) } },
                    label = { Text("الكمية") },
                    isError = (Scanner.num(line.qty) ?: 0.0) <= 0,
                    singleLine = true,
                    keyboardOptions = kb,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    line.price,
                    { v -> vm.edit(line.id) { it.copy(price = v) } },
                    label = { Text("السعر") },
                    isError = (Scanner.num(line.price) ?: -1.0) < 0,
                    singleLine = true,
                    keyboardOptions = kb,
                    modifier = Modifier.weight(1f)
                )
            }
            OutlinedButton(
                onClick = { picking = true },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = if (line.pid == null) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.primary
                )
            ) {
                Text(line.pname ?: "⚠ اختر المنتج يدوياً")
            }
            if (line.pid != null && line.score < 0.85) {
                Text(
                    "تطابق تقريبي، راجع المنتج",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.tertiary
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
            title = { Text("اختر المنتج") },
            confirmButton = {
                TextButton(onClick = { picking = false }) { Text("إلغاء") }
            },
            text = {
                Column {
                    OutlinedTextField(
                        q,
                        { q = it },
                        label = { Text("بحث") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    LazyColumn(Modifier.heightIn(max = 320.dp)) {
                        items(list, key = { it.id }) { p ->
                            Text(
                                p.name,
                                Modifier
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
