package com.example.appunti

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

enum class Tool { WRITE, PEN, HIGH, ERASE }

class Pending(val y0: Float, val img: Long, val txt: Long)

class Ink(val color: Color, val width: Float, val pts: List<Float>)

class Block(val id: Long, val type: String, text: String = "", val file: String = "", scale: Float = 1f) {
    var tfv by mutableStateOf(TextFieldValue(text, TextRange(text.length)))
    var scale by mutableStateOf(scale)
    val text: String get() = tfv.text
}

private var nextBlockId = 1L
private fun newBlockId() = nextBlockId++

private fun loadDoc(c: Context, id: String, blocks: MutableList<Block>, strokes: MutableList<Ink>) {
    val jf = Store.json(c, id)
    if (jf.exists()) {
        try {
            val j = JSONObject(jf.readText())
            val a = j.getJSONArray("blocks")
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                blocks.add(Block(newBlockId(), o.getString("t"), o.optString("v"), o.optString("f"), o.optDouble("s", 1.0).toFloat()))
            }
            val s = j.optJSONArray("ink")
            if (s != null) for (i in 0 until s.length()) {
                val o = s.getJSONObject(i)
                val p = o.getJSONArray("p")
                strokes.add(Ink(Color(o.getInt("c")), o.getDouble("w").toFloat(), List(p.length()) { p.getDouble(it).toFloat() }))
            }
        } catch (e: Exception) { }
    } else {
        val t = Store.readText(c, id)
        if (t != null) {
            blocks.add(Block(newBlockId(), "t", t))
        } else if (Store.png(c, id).exists()) {
            Store.png(c, id).copyTo(Store.img(c, "$id.png"), true)
            blocks.add(Block(newBlockId(), "i", file = "$id.png"))
        }
    }
    if (blocks.isEmpty() || blocks.last().type != "t") blocks.add(Block(newBlockId(), "t"))
}

private fun toJson(blocks: List<Block>, strokes: List<Ink>): String {
    val a = JSONArray()
    blocks.forEach { a.put(JSONObject().put("t", it.type).put("v", it.text).put("f", it.file).put("s", it.scale.toDouble())) }
    val s = JSONArray()
    strokes.forEach { k ->
        val p = JSONArray()
        k.pts.forEach { p.put(it.toDouble()) }
        s.put(JSONObject().put("c", k.color.toArgb()).put("w", k.width.toDouble()).put("p", p))
    }
    return JSONObject().put("blocks", a).put("ink", s).toString()
}

private fun eraseAt(list: MutableList<Ink>, x: Float, y: Float) {
    val r = 0.03f
    list.removeAll { k ->
        var hit = false
        var i = 0
        while (i < k.pts.size - 1) {
            val dx = k.pts[i] - x
            val dy = k.pts[i + 1] - y
            if (dx * dx + dy * dy < r * r) { hit = true; break }
            i += 2
        }
        hit
    }
}

@Composable
private fun ColorDot(col: Color, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(34.dp).clip(CircleShape).background(col)
            .border(if (selected) 4.dp else 1.dp, if (selected) MaterialTheme.colorScheme.primary else Color.Gray, CircleShape)
            .clickable { onClick() }
    )
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
@Composable
fun NoteEditor(id: String?, onDone: () -> Unit) {
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    val rid = remember { id ?: System.currentTimeMillis().toString() }
    val blocks = remember { mutableStateListOf<Block>() }
    val strokes = remember { mutableStateListOf<Ink>() }
    val history = remember { ArrayList<List<Ink>>() }
    remember {
        if (id != null) loadDoc(c, rid, blocks, strokes) else blocks.add(Block(newBlockId(), "t"))
        true
    }
    var tool by remember { mutableStateOf(Tool.WRITE) }
    var color by remember { mutableStateOf(Color.Black) }
    var fingerDraws by remember { mutableStateOf(true) }
    var focusId by remember { mutableLongStateOf(-1L) }
    var live by remember { mutableStateOf<List<Float>>(emptyList()) }
    var photoFile by remember { mutableStateOf<File?>(null) }
    var kb by remember { mutableIntStateOf(0) }
    val requesters = remember { HashMap<Long, FocusRequester>() }
    val keyboard = LocalSoftwareKeyboardController.current
    val layer = rememberGraphicsLayer()
    val scroll = rememberScrollState()
    val density = LocalDensity.current
    val coordsMap = remember { HashMap<Long, LayoutCoordinates>() }
    val holder = remember { arrayOfNulls<LayoutCoordinates>(1) }
    var contentW by remember { mutableIntStateOf(1) }
    var pending by remember { mutableStateOf<Pending?>(null) }
    val inkMax = strokes.maxOfOrNull { k ->
        var m = 0f
        var i = 1
        while (i < k.pts.size) { if (k.pts[i] > m) m = k.pts[i]; i += 2 }
        m
    } ?: 0f
    val inkMinH = with(density) { if (inkMax > 0f && contentW > 1) (inkMax * contentW + 160f).toDp() else 0.dp }

    val penColor = if (tool == Tool.HIGH) Color(0x66FFEB3B) else color
    val penWidth = if (tool == Tool.HIGH) 0.04f else 0.005f

    LaunchedEffect(kb) {
        if (kb > 0) {
            delay(200)
            val t = blocks.firstOrNull { it.id == focusId && it.type == "t" } ?: blocks.lastOrNull { it.type == "t" }
            if (t != null) {
                try { requesters[t.id]?.requestFocus() } catch (e: Exception) { }
                keyboard?.show()
            }
        }
    }

    LaunchedEffect(pending) {
        val p = pending
        if (p != null) {
            var h = 0
            for (n in 0 until 40) {
                val a = coordsMap[p.img]
                val b = coordsMap[p.txt]
                if (a != null && b != null && a.isAttached && b.isAttached) { h = a.size.height + b.size.height; break }
                delay(50)
            }
            if (h > 0 && contentW > 1) {
                val dy = h.toFloat() / contentW
                val moved = strokes.map { k ->
                    var sum = 0f
                    var cnt = 0
                    var i = 1
                    while (i < k.pts.size) { sum += k.pts[i]; cnt++; i += 2 }
                    if (cnt > 0 && sum / cnt > p.y0)
                        Ink(k.color, k.width, k.pts.mapIndexed { idx, v -> if (idx % 2 == 1) v + dy else v })
                    else k
                }
                strokes.clear()
                strokes.addAll(moved)
            }
            pending = null
        }
    }

    fun insertImage(uri: Uri) {
        val bmp = Store.decodeUri(c, uri) ?: return
        val name = System.currentTimeMillis().toString() + ".jpg"
        Store.img(c, name).outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        val idx = blocks.indexOfFirst { it.id == focusId }.let { if (it < 0) blocks.lastIndex else it }
        val bc = blocks.getOrNull(idx)?.let { coordsMap[it.id] }
        val cc = holder[0]
        val y0 = if (bc != null && cc != null && bc.isAttached && cc.isAttached && contentW > 1)
            cc.localPositionOf(bc, Offset(0f, bc.size.height.toFloat())).y / contentW
        else null
        val ib = Block(newBlockId(), "i", file = name, scale = 0.6f)
        val tb = Block(newBlockId(), "t")
        blocks.add(idx + 1, ib)
        blocks.add(idx + 2, tb)
        pending = if (y0 != null) Pending(y0, ib.id, tb.id) else null
    }

    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) insertImage(uri)
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val f = photoFile
        if (ok && f != null) insertImage(Uri.fromFile(f))
    }

    fun save() {
        val allText = blocks.filter { it.type == "t" }.joinToString("\n") { it.text }.trim()
        val has = allText.isNotEmpty() || blocks.any { it.type == "i" } || strokes.isNotEmpty()
        if (!has) { onDone(); return }
        val json = toJson(blocks, strokes)
        scope.launch {
            val bmp = try {
                val raw = layer.toImageBitmap().asAndroidBitmap()
                val sw = raw.copy(Bitmap.Config.ARGB_8888, false) ?: raw
                val h = (sw.height * 600f / sw.width).toInt().coerceAtLeast(1)
                Bitmap.createScaledBitmap(sw, 600, h, true)
            } catch (e: Exception) {
                Store.textBitmap(allText)
            }
            Store.saveDoc(c, rid, json, allText, bmp)
            onDone()
        }
    }

    BackHandler { save() }

    val groups = mutableListOf<Pair<Block?, MutableList<Block>>>(Pair(null, mutableListOf()))
    blocks.forEach { b ->
        if (b.type == "p") groups.add(Pair(b, mutableListOf())) else groups.last().second.add(b)
    }

    Column(Modifier.fillMaxSize().systemBarsPadding().imePadding().padding(8.dp)) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { save() }) { Text("Salva") }
            OutlinedButton(onClick = onDone) { Text("Esci senza salvare") }
            OutlinedButton(onClick = {
                if (history.isNotEmpty()) {
                    val prev = history.removeAt(history.lastIndex)
                    strokes.clear(); strokes.addAll(prev)
                }
            }) { Text("Indietro") }
        }
        Row(
            Modifier.padding(top = 6.dp).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
        ) {
            FilterChip(tool == Tool.WRITE, { tool = Tool.WRITE; kb++ }, { Text("Scrivi") })
            FilterChip(tool == Tool.PEN, { tool = Tool.PEN }, { Text("Penna") })
            FilterChip(tool == Tool.HIGH, { tool = Tool.HIGH }, { Text("Evidenzia") })
            FilterChip(tool == Tool.ERASE, { tool = Tool.ERASE }, { Text("Gomma") })
            ColorDot(Color.Black, color == Color.Black) { color = Color.Black; tool = Tool.PEN }
            ColorDot(Color(0xFFD32F2F), color == Color(0xFFD32F2F)) { color = Color(0xFFD32F2F); tool = Tool.PEN }
            ColorDot(Color(0xFF1976D2), color == Color(0xFF1976D2)) { color = Color(0xFF1976D2); tool = Tool.PEN }
            ColorDot(Color(0xFF388E3C), color == Color(0xFF388E3C)) { color = Color(0xFF388E3C); tool = Tool.PEN }
        }
        Row(Modifier.padding(top = 6.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = {
                val f = File(c.cacheDir, "photo.jpg")
                photoFile = f
                camera.launch(FileProvider.getUriForFile(c, "com.example.appunti.fileprovider", f))
            }) { Text("+ Foto") }
            FilledTonalButton(onClick = {
                gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }) { Text("+ Galleria") }
            FilledTonalButton(onClick = {
                blocks.add(Block(newBlockId(), "p"))
                val nb = Block(newBlockId(), "t")
                blocks.add(nb)
                focusId = nb.id
                tool = Tool.WRITE
                scope.launch { delay(200); scroll.animateScrollTo(scroll.maxValue) }
            }) { Text("+ Pagina") }
            FilterChip(fingerDraws, { fingerDraws = !fingerDraws }, { Text(if (fingerDraws) "Dito: disegna" else "Dito: scorre") })
        }
        Box(Modifier.weight(1f).fillMaxWidth().padding(top = 6.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp))) {
            Column(Modifier.fillMaxSize().verticalScroll(scroll, enabled = !(tool != Tool.WRITE && fingerDraws))) {
                Box(
                    Modifier.fillMaxWidth().defaultMinSize(minHeight = inkMinH)
                        .onGloballyPositioned { holder[0] = it }
                        .onSizeChanged { contentW = it.width }
                        .drawWithContent {
                            layer.record { this@drawWithContent.drawContent() }
                            drawLayer(layer)
                        }
                        .background(Color.White)
                ) {
                    Column(Modifier.fillMaxWidth()) {
                        groups.forEachIndexed { gi, g ->
                            if (gi > 0) {
                                Box(
                                    Modifier.fillMaxWidth().height(30.dp).background(Color(0xFFE0E0E0))
                                        .combinedClickable(onClick = {}, onLongClick = { g.first?.let { blocks.remove(it) } }),
                                    contentAlignment = androidx.compose.ui.Alignment.Center
                                ) { Text("Pagina ${gi + 1}  (tieni premuto per eliminare)", color = Color.DarkGray, fontSize = 12.sp) }
                            }
                            Column(Modifier.fillMaxWidth().defaultMinSize(minHeight = 520.dp)) {
                                g.second.forEach { b ->
                                    key(b.id) {
                                        if (b.type == "t") {
                                            val req = requesters.getOrPut(b.id) { FocusRequester() }
                                            BasicTextField(
                                                value = b.tfv,
                                                onValueChange = { b.tfv = it },
                                                textStyle = TextStyle(color = Color.Black, fontSize = 18.sp),
                                                cursorBrush = SolidColor(Color.Black),
                                                modifier = Modifier.onGloballyPositioned { coordsMap[b.id] = it }.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                                                    .padding(horizontal = 12.dp, vertical = 6.dp)
                                                    .focusRequester(req)
                                                    .onFocusChanged { if (it.isFocused) focusId = b.id },
                                                decorationBox = { inner ->
                                                    Box {
                                                        if (blocks.size == 1 && b.text.isEmpty()) Text("Scrivi qui...", color = Color.Gray, fontSize = 18.sp)
                                                        inner()
                                                    }
                                                }
                                            )
                                        } else if (b.type == "i") {
                                            val bmp = remember(b.file) { BitmapFactory.decodeFile(Store.img(c, b.file).path) }
                                            if (bmp != null) Image(
                                                bmp.asImageBitmap(), null,
                                                Modifier.onGloballyPositioned { coordsMap[b.id] = it }.fillMaxWidth(b.scale).combinedClickable(
                                                    onClick = {
                                                        b.scale = when {
                                                            b.scale > 0.8f -> 0.6f
                                                            b.scale > 0.5f -> 0.35f
                                                            else -> 1f
                                                        }
                                                    },
                                                    onLongClick = { blocks.remove(b) }
                                                ),
                                                contentScale = ContentScale.FillWidth
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    val drawMod = if (tool == Tool.WRITE) Modifier else Modifier.pointerInput(tool, color, fingerDraws) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            if (!(fingerDraws || down.type == PointerType.Stylus)) return@awaitEachGesture
                            down.consume()
                            val w = size.width.toFloat()
                            history.add(strokes.toList())
                            if (history.size > 40) history.removeAt(0)
                            val pts = mutableListOf(down.position.x / w, down.position.y / w)
                            if (tool == Tool.ERASE) eraseAt(strokes, pts[0], pts[1]) else live = pts.toList()
                            while (true) {
                                val ev = awaitPointerEvent()
                                val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                if (!ch.pressed) break
                                ch.consume()
                                val x = ch.position.x / w
                                val y = ch.position.y / w
                                if (tool == Tool.ERASE) eraseAt(strokes, x, y) else { pts.add(x); pts.add(y); live = pts.toList() }
                            }
                            if (tool != Tool.ERASE) {
                                if (pts.size == 2) { pts.add(pts[0]); pts.add(pts[1]) }
                                strokes.add(Ink(penColor, penWidth, pts.toList()))
                            }
                            live = emptyList()
                        }
                    }
                    Canvas(Modifier.matchParentSize().then(drawMod)) {
                        val w = size.width
                        fun line(col: Color, wd: Float, p: List<Float>) {
                            if (p.size < 4) return
                            val path = Path().apply {
                                moveTo(p[0] * w, p[1] * w)
                                var i = 2
                                while (i < p.size - 1) { lineTo(p[i] * w, p[i + 1] * w); i += 2 }
                            }
                            drawPath(path, col, style = Stroke(wd * w, cap = StrokeCap.Round, join = StrokeJoin.Round))
                        }
                        strokes.forEach { line(it.color, it.width, it.pts) }
                        line(penColor, penWidth, live)
                    }
                }
            }
        }
    }
}
