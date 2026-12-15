package com.k1taproject.goshootfilm.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.res.painterResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.k1taproject.goshootfilm.R
import com.k1taproject.goshootfilm.SyncState
import com.k1taproject.goshootfilm.ui.GsfAmber
import com.k1taproject.goshootfilm.ui.GsfBorder
import kotlinx.serialization.json.JsonObject
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.k1taproject.goshootfilm.GsfViewModel
import com.k1taproject.goshootfilm.data.EntityRecord
import com.k1taproject.goshootfilm.data.int
import com.k1taproject.goshootfilm.data.obj
import com.k1taproject.goshootfilm.data.optionalText
import com.k1taproject.goshootfilm.data.text
import com.k1taproject.goshootfilm.ui.GsfMuted
import com.k1taproject.goshootfilm.ui.GsfText
import com.k1taproject.goshootfilm.ui.components.EmptyState
import com.k1taproject.goshootfilm.ui.components.ScreenHeader
import com.k1taproject.goshootfilm.ui.components.ThumbnailFor

@Composable
fun RollsScreen(vm: GsfViewModel, onHome: () -> Unit, onPair: () -> Unit, onRoll: (String) -> Unit) {
    CollectionList(vm, true, onRoll) {
        val settings by vm.settings.collectAsStateWithLifecycle()
        val state by vm.syncState.collectAsStateWithLifecycle()
        Row {
            IconButton(onClick = onHome) {
                Icon(painterResource(R.drawable.ic_chart), "概览", tint = GsfText)
            }
            if (state is SyncState.Failed) {
                TextButton(onClick = onHome) { Text("查看同步状态") }
            } else if (state is SyncState.Running) {
                TextButton(onClick = onHome) { Text("同步中") }
            } else {
                IconButton(onClick = { if (settings.serverUrl.isBlank()) onPair() else vm.sync() }) {
                    Icon(painterResource(R.drawable.ic_sync), "同步", tint = GsfText)
                }
            }
        }
    }
}

@Composable
fun AlbumsScreen(vm: GsfViewModel, onAlbum: (String) -> Unit) {
    CollectionList(vm, false, onAlbum)
}

@Composable
private fun CollectionList(
    vm: GsfViewModel,
    film: Boolean,
    onOpen: (String) -> Unit,
    actions: (@Composable () -> Unit)? = null,
) {
    val type = if (film) "roll" else "digital_album"
    val title = if (film) "拍摄卷" else "数码相册"
    val records by remember(type) { vm.entitiesFlow(type) }.collectAsStateWithLifecycle(initialValue = emptyList())
    var filter by rememberSaveable { mutableStateOf(false) }
    var search by rememberSaveable { mutableStateOf("") }
    var latest by rememberSaveable { mutableStateOf(true) }
    val rows = remember(records, search, latest) {
        val date = if (film) "shotMonth" else "shotDate"
        val sorted = records.map { it to it.obj() }.filter { (_, data) ->
            search.isBlank() || listOf(date, "city", "cameraInfo", "filmInfo", "cameraModel", "title", "scanner", "index")
                .any { data.text(it).contains(search.trim(), ignoreCase = true) }
        }.sortedWith(compareByDescending<Pair<EntityRecord, JsonObject>> { it.second.text(date) }
            .thenByDescending { it.second.int("index") ?: 0 })
        if (latest) sorted else sorted.asReversed()
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp).padding(top = 12.dp)) {
        ScreenHeader(title, action = actions)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = {
                filter = !filter
                if (!filter) search = ""
            }) {
                Icon(painterResource(R.drawable.ic_filter), null, tint = if (filter) GsfAmber else GsfText)
                Text(" 筛选", color = if (filter) GsfAmber else GsfText)
            }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { latest = !latest }) {
                Text(if (latest) "拍摄月份 ↓" else "拍摄月份 ↑", color = GsfMuted)
            }
        }
        if (filter) {
            OutlinedTextField(value = search, onValueChange = { search = it }, singleLine = true,
                placeholder = { Text("搜地点、月份、机身或型号") }, modifier = Modifier.fillMaxWidth())
        }
        if (rows.isEmpty()) {
            EmptyState(if (search.isBlank()) "还没有同步任何$title" else "没有匹配的记录")
        } else {
            LazyColumn {
                items(rows, key = { it.first.syncId }) { (item, _) ->
                    if (film) RollCard(item, vm) { onOpen(item.syncId) }
                    else AlbumCard(item, vm) { onOpen(item.syncId) }
                }
            }
        }
    }
}

@Composable
fun RollCard(roll: EntityRecord, vm: GsfViewModel, onClick: () -> Unit) {
    val data = roll.obj()
    HorizontalDivider(color = GsfBorder)
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ThumbnailFor(
                vm = vm,
                type = "film_photo",
                syncId = data.text("coverPhotoSyncId"),
                modifier = Modifier.size(width = 104.dp, height = 78.dp),
            )
            Spacer(Modifier.size(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = data.text("filmInfo").ifBlank { "未记录型号" },
                    color = GsfText,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = (data.int("index") ?: 0).toString().padStart(3, '0'),
                        color = GsfAmber,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(
                        text = "  " + data.text("city").ifBlank { "未记录地点" },
                        color = GsfMuted,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(3.dp))
                Text(
                    text = listOf(data.text("cameraInfo"), data.text("shotMonth"))
                        .filter { it.isNotBlank() }
                        .joinToString(" · "),
                    color = GsfMuted,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                data.optionalText("note")?.let {
                    Spacer(Modifier.height(3.dp))
                    Text(
                        it,
                        color = GsfMuted,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    "${data.int("photoCount") ?: 0}",
                    color = GsfMuted,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Bold,
                )
                Text("张", color = GsfMuted, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
fun AlbumCard(album: EntityRecord, vm: GsfViewModel, onClick: () -> Unit) {
    val data = album.obj()
    HorizontalDivider(color = GsfBorder)
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ThumbnailFor(
                vm = vm,
                type = "digital_photo",
                syncId = data.text("coverPhotoSyncId"),
                modifier = Modifier.size(width = 104.dp, height = 78.dp),
            )
            Spacer(Modifier.size(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = data.text("title").ifBlank { "Album" },
                    color = GsfText,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = listOf(
                        listOf(data.text("cameraBrand"), data.text("cameraModel"))
                            .filter { it.isNotBlank() }
                            .joinToString(" "),
                        data.text("city"),
                    ).filter { it.isNotBlank() }.joinToString(" · "),
                    color = GsfMuted,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    "${data.int("photoCount") ?: 0}",
                    color = GsfMuted,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Bold,
                )
                Text("张", color = GsfMuted, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}
