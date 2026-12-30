package app.adbphon

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.File

/** 45.0: строка живого фильтра по имени над списком панели. Нажатие на крестик закрывает фильтр и показывает всё. */
@Composable
internal fun FmFilterBar(p: FmPane) {
    val fr = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { fr.requestFocus() } }
    val prim = MaterialTheme.colorScheme.primary
    Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 3.dp).clip(RoundedCornerShape(8.dp)).background(prim.copy(alpha = .10f)).padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.FilterList, null, Modifier.size(18.dp), tint = prim)
        Box(Modifier.weight(1f).padding(horizontal = 8.dp, vertical = 8.dp)) {
            if (p.filterQ.isEmpty()) Text(stringResource(R.string.x45_filter_hint), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .5f))
            BasicTextField(
                value = p.filterQ, onValueChange = { p.filterQ = it }, singleLine = true,
                textStyle = TextStyle(fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(prim),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { }),
                modifier = Modifier.fillMaxWidth().focusRequester(fr),
            )
        }
        Icon(Icons.Filled.Close, stringResource(R.string.x45_filter_close), Modifier.size(36.dp).clip(CircleShape).clickable { p.filterOn = false; p.filterQ = "" }.padding(8.dp), tint = MaterialTheme.colorScheme.onSurface.copy(alpha = .7f))
    }
}

/** Папка показывается плиткой сама, если выбрано «Для папок с медиа» и не меньше половины файлов в ней фото и видео. */
internal fun fmGridAuto(p: FmPane, items: List<FmItem>): Boolean {
    if (X45.gridMode == 2) return true
    if (X45.gridMode == 0) return false
    val files = items.filter { !it.isDir }
    if (files.isEmpty()) return false
    val media = files.count { val c = fileCat(it.ext); c == FCat.PHOTO || c == FCat.VIDEO }
    return media * 2 >= files.size
}

/** Плитка (сетка) вместо списка: крупные миниатюры фото и видео, под ними имя. Нажатие, долгое нажатие и правая кнопка мыши как в списке. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun FmGrid(p: FmPane, items: List<FmItem>, modifier: Modifier) {
    val st = rememberLazyGridState()
    val tv = Marq.tv
    LaunchedEffect(p.path) { runCatching { st.scrollToItem(0) } }
    LaunchedEffect(p.scrollToName, items) {
        val n = p.scrollToName ?: return@LaunchedEffect
        val i = items.indexOfFirst { it.name == n }
        if (i >= 0) { st.scrollToItem(i); if (p.scrollMark) p.selected = setOf(n); p.scrollMark = true; p.scrollToName = null }
    }
    LazyVerticalGrid(GridCells.Adaptive(if (tv) 150.dp else 104.dp), modifier = modifier, state = st, contentPadding = androidx.compose.foundation.layout.PaddingValues(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        items(items, key = { it.name }) { f -> FmGridCell(p, f) }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FmGridCell(p: FmPane, f: FmItem) {
    val prim = MaterialTheme.colorScheme.primary
    val full = FmIo.join(p.path, f.name)
    val sel = Fm.isSel(p, f.name)
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    val menu = { Fm.active = p.id; p.menuFor = f.name }
    Box(Modifier.fillMaxWidth()) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                .background(if (sel) prim.copy(alpha = .25f) else if (hovered) prim.copy(alpha = .14f) else Color.Transparent)
                .hoverable(hover)
                .pointerInput(f.name) {
                    // правая кнопка мыши: то же меню, что у долгого нажатия
                    awaitEachGesture {
                        val d = awaitFirstDown(requireUnconsumed = false)
                        if (d.type == PointerType.Mouse && currentEvent.buttons.isSecondaryPressed) { d.consume(); menu() }
                    }
                }
                .combinedClickable(onClick = {
                    Fm.active = p.id; p.lastName = f.name
                    if (p.selected.isNotEmpty()) Fm.toggleSel(p, f.name) else if (f.isDir) Fm.open(p, f.name) else Fm.openFile(p, f)
                }, onLongClick = menu)
                .padding(4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(Modifier.fillMaxWidth().aspectRatio(1f), contentAlignment = Alignment.Center) {
                if (f.isDir) FolderOrAppIcon(full, UiPrefs.folderColor(folderKey(p, full)) ?: UiPrefs.folderDefault, false, 56.dp, Modifier, customKey = "f:" + folderKey(p, full))
                else {
                    val c = fileCat(f.ext)
                    if (c == FCat.PHOTO || c == FCat.VIDEO) Box(Modifier.fillMaxSize().clip(RoundedCornerShape(8.dp))) { FileTypeIcon(f.name, f.ext, full, 200.dp, Modifier.fillMaxSize()) }
                    else FileTypeIcon(f.name, f.ext, if (p.src == "local") full else null, 56.dp)
                }
            }
            Text(f.name, Modifier.fillMaxWidth().padding(top = 2.dp), fontSize = 11.sp, lineHeight = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
        }
        // кружок отметки в углу плитки
        Box(Modifier.align(Alignment.TopEnd).padding(6.dp).size(24.dp).clip(CircleShape)
            .background(if (sel) prim else Color.Black.copy(alpha = .35f))
            .focusProperties { canFocus = false }   // пульт: на плитке один фокус, отметка ставится через меню (Menu/долгое ОК)
            .clickable { Fm.active = p.id; Fm.toggleSel(p, f.name) }, contentAlignment = Alignment.Center) {
            if (sel) Icon(Icons.Filled.Check, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onPrimary)
        }
        FmGridItemMenu(p, f)
    }
}

// ---------------- карта диска ----------------

private class MapRow(val name: String, val isDir: Boolean, val bytes: Long)

/** Размер файла или папки с содержимым; не заходит по ссылкам, прекращается, когда окно закрыто. */
private suspend fun treeBytes(root: File): Long {
    var total = 0L
    val stack = ArrayDeque<File>(); stack.add(root)
    while (stack.isNotEmpty()) {
        if (!kotlinx.coroutines.currentCoroutineContext().isActive) return total
        val d = stack.removeLast()
        val kids = runCatching { d.listFiles() }.getOrNull() ?: continue
        for (k in kids) {
            if (runCatching { java.nio.file.Files.isSymbolicLink(k.toPath()) }.getOrDefault(false)) continue
            if (k.isDirectory) stack.add(k) else total += runCatching { k.length() }.getOrDefault(0L)
        }
    }
    return total
}

/** Окно «Карта диска»: из чего состоит занятое место в текущей папке (подпапки и файлы по размеру, полоса долей сверху). Работает для папок этого устройства. */
@Composable
internal fun DiskMapDialog(p: FmPane, close: () -> Unit) {
    val rows = remember { mutableStateListOf<MapRow>() }
    var busy by remember { mutableStateOf(true) }
    var filesBytes by remember { mutableStateOf(0L) }
    val local = p.src == "local"
    val path = p.path
    val free = remember { runCatching { val s = android.os.StatFs(path); s.availableBytes to s.totalBytes }.getOrNull() }
    LaunchedEffect(path) {
        if (!local) { busy = false; return@LaunchedEffect }
        withContext(Dispatchers.IO) {
            val kids = runCatching { File(path).listFiles() }.getOrNull() ?: emptyArray()
            var loose = 0L
            for (k in kids) {
                if (!isActive) return@withContext
                if (runCatching { java.nio.file.Files.isSymbolicLink(k.toPath()) }.getOrDefault(false)) continue
                if (k.isDirectory) {
                    val b = treeBytes(k)
                    withContext(Dispatchers.Main) { rows.add(MapRow(k.name, true, b)); rows.sortByDescending { it.bytes } }
                } else loose += runCatching { k.length() }.getOrDefault(0L)
            }
            withContext(Dispatchers.Main) { filesBytes = loose }
        }
        busy = false
    }
    val total = rows.sumOf { it.bytes } + filesBytes
    val prim = MaterialTheme.colorScheme.primary
    val palette = listOf(prim, Color(0xFF2E9E4F), Color(0xFFF57C00), Color(0xFF8E24AA), Color(0xFF00897B), Color(0xFFD81B60), Color(0xFF5C6BC0), Color(0xFF6D4C41))
    LAlertDialog(
        onDismissRequest = close, wide = true,
        title = { Text(stringResource(R.string.x45_map)) },
        text = {
            Column {
                if (!local) Text(stringResource(R.string.x45_map_local), fontSize = 13.sp)
                else {
                    Text(path, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .6f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(if (busy) stringResource(R.string.x45_map_busy) + " " + fmSize(total) else stringResource(R.string.x45_map_title, fmSize(total)), fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp, bottom = 6.dp))
                    free?.let { (a, t) -> Text(stringResource(R.string.x45_map_free, fmSize(a), fmSize(t)), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .7f), modifier = Modifier.padding(bottom = 6.dp)) }
                    // полоса долей: крупнейшие части, остальное серым
                    if (total > 0) Row(Modifier.fillMaxWidth().size(width = 10.dp, height = 18.dp).fillMaxWidth().clip(RoundedCornerShape(5.dp))) {
                        val top = rows.take(7)
                        top.forEachIndexed { i, r -> val w = r.bytes.toFloat() / total; if (w > 0.002f) Box(Modifier.weight(w).fillMaxHeight().background(palette[i % palette.size])) }
                        val fl = filesBytes.toFloat() / total; if (fl > 0.002f) Box(Modifier.weight(fl).fillMaxHeight().background(Color.Gray))
                        val rest = (rows.drop(7).sumOf { it.bytes }).toFloat() / total; if (rest > 0.002f) Box(Modifier.weight(rest).fillMaxHeight().background(Color.DarkGray))
                    }
                    if (!busy && rows.isEmpty() && filesBytes == 0L) Text(stringResource(R.string.x45_map_empty), fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
                    BarLazyColumn(Modifier.heightIn(max = 340.dp).padding(top = 8.dp)) {
                        val all = rows.toList()
                        items(all.size) { i ->
                            val r = all[i]
                            val frac = if (total > 0) r.bytes.toFloat() / total else 0f
                            Column(Modifier.fillMaxWidth().clickable { close(); Fm.active = p.id; Fm.open(p, r.name) }.padding(vertical = 4.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(Modifier.size(10.dp).clip(CircleShape).background(if (i < 7) palette[i % palette.size] else Color.DarkGray))
                                    Text(r.name, Modifier.weight(1f).padding(horizontal = 8.dp), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(fmSize(r.bytes) + "  " + (frac * 100).toInt().coerceAtLeast(if (r.bytes > 0) 1 else 0) + "%", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .7f))
                                }
                                Box(Modifier.fillMaxWidth().padding(top = 3.dp).size(width = 10.dp, height = 4.dp).fillMaxWidth().clip(RoundedCornerShape(2.dp)).background(MaterialTheme.colorScheme.onSurface.copy(alpha = .1f))) {
                                    Box(Modifier.fillMaxWidth(frac.coerceIn(0f, 1f)).fillMaxHeight().background(if (i < 7) palette[i % palette.size] else Color.DarkGray))
                                }
                            }
                        }
                        if (filesBytes > 0) item {
                            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(10.dp).clip(CircleShape).background(Color.Gray))
                                Text(stringResource(R.string.x45_map_files), Modifier.weight(1f).padding(horizontal = 8.dp), fontSize = 13.sp)
                                Text(fmSize(filesBytes), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .7f))
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(close) { Text(stringResource(R.string.btn_close)) } },
    )
}
