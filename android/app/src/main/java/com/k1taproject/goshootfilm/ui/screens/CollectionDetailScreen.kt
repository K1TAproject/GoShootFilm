package com.k1taproject.goshootfilm.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import android.widget.Toast
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.k1taproject.goshootfilm.GsfViewModel
import com.k1taproject.goshootfilm.data.EditCacheStatus
import com.k1taproject.goshootfilm.data.EntityRecord
import com.k1taproject.goshootfilm.data.bool
import com.k1taproject.goshootfilm.data.int
import com.k1taproject.goshootfilm.data.obj
import com.k1taproject.goshootfilm.data.optionalText
import com.k1taproject.goshootfilm.data.text
import com.k1taproject.goshootfilm.ui.GsfBorder
import com.k1taproject.goshootfilm.ui.GsfCyan
import com.k1taproject.goshootfilm.ui.GsfDanger
import com.k1taproject.goshootfilm.ui.GsfMuted
import com.k1taproject.goshootfilm.ui.GsfAmber
import com.k1taproject.goshootfilm.ui.GsfSurface
import com.k1taproject.goshootfilm.ui.GsfText
import com.k1taproject.goshootfilm.ui.components.EmptyState
import com.k1taproject.goshootfilm.ui.components.InfoLine
import com.k1taproject.goshootfilm.ui.components.ScreenHeader
import com.k1taproject.goshootfilm.ui.components.ThumbnailFor
import kotlinx.coroutines.launch
import java.io.File

@Composable
fun CollectionDetailScreen(
    vm: GsfViewModel,
    kind: String,
    syncId: String,
    onBack: () -> Unit,
) {
    var parent by remember { mutableStateOf<EntityRecord?>(null) }
    var viewerId by remember { mutableStateOf("") }
    var viewerFile by remember { mutableStateOf<File?>(null) }
    var downloadingPhotoId by remember { mutableStateOf<String?>(null) }
    var downloadedBytes by remember { mutableStateOf(0L) }
    var totalBytes by remember { mutableStateOf(0L) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val settings by vm.settings.collectAsStateWithLifecycle()
    val photoType = if (kind == "roll") "film_photo" else "digital_photo"
    val allPhotos by remember(photoType) { vm.entitiesFlow(photoType) }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val photos = remember(allPhotos, kind, syncId) {
        if (kind == "roll") {
            allPhotos
                .filter { it.obj().text("rollSyncId") == syncId }
                .sortedBy { it.obj().int("frameNumber") ?: 0 }
        } else {
            allPhotos
                .filter { it.obj().text("albumSyncId") == syncId }
                .sortedBy { it.obj().text("pairingKey") }
        }
    }

    fun openPhoto(photo: EntityRecord) {
        if (downloadingPhotoId != null) return
        downloadingPhotoId = photo.syncId
        scope.launch {
            try {
                val asset = vm.editOriginal(photo.entityType, photo.syncId)
                if (asset == null || !asset.available) {
                    Toast.makeText(
                        context,
                        "该照片暂无调色图",
                        Toast.LENGTH_SHORT,
                    ).show()
                    return@launch
                }
                val local = vm.localEditFile(asset.id)
                if (local != null) {
                    viewerId = photo.syncId
                    viewerFile = local
                } else if (settings.serverUrl.isBlank()) {
                    Toast.makeText(
                        context,
                        "调色图尚未下载到本机，连接电脑后可下载",
                        Toast.LENGTH_SHORT,
                    ).show()
                } else {
                    downloadedBytes = 0
                    totalBytes = asset.byteSize ?: 0
                    try {
                        val wasOpen = viewerFile != null
                        val downloaded = vm.downloadEditOriginal(asset.id) { done, total ->
                            downloadedBytes = done
                            totalBytes = total
                        }
                        if (!wasOpen || viewerFile != null) {
                            viewerFile = downloaded
                            viewerId = photo.syncId
                        }
                    } catch (error: Exception) {
                        Toast.makeText(
                            context,
                            error.message ?: "调色图下载失败",
                            Toast.LENGTH_LONG,
                        ).show()
                    }
                }
            } finally {
                downloadingPhotoId = null
            }
        }
    }

    val editCount = remember(photos) { photos.count { it.obj().bool("editAvailable") } }

    LaunchedEffect(kind, syncId) {
        parent = vm.entity(kind, syncId)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("‹ 返回", color = GsfMuted) }
            Spacer(Modifier.weight(1f))
            Text("${photos.size} 张 · $editCount 张调色", color = GsfMuted)
        }
        if (downloadingPhotoId != null) {
            Text("正在下载调色图…", color = GsfCyan, style = MaterialTheme.typography.labelSmall)
            if (totalBytes > 0) {
                LinearProgressIndicator(
                    progress = {
                        (downloadedBytes.toFloat() / totalBytes).coerceIn(0f, 1f)
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            Spacer(Modifier.height(8.dp))
        }
        if (photos.isEmpty()) {
            CollectionInfo(vm, parent, kind)
            EmptyState("还没有照片")
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(100.dp),
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    CollectionInfo(vm, parent, kind)
                }
                items(photos, key = { it.syncId }) { photo ->
                    PhotoGridCard(
                        vm = vm,
                        photo = photo,
                        enabled = downloadingPhotoId == null,
                        onClick = {
                            openPhoto(photo)
                        },
                    )
                }
            }
        }
    }

    viewerFile?.let { file ->
        PhotoViewerDialog(
            file = file,
            vm = vm,
            photos = photos,
            selectedId = viewerId,
            loading = downloadingPhotoId != null,
            onSelect = ::openPhoto,
            onDismiss = { viewerFile = null; viewerId = "" },
        )
    }
}

@Composable
private fun CollectionInfo(vm: GsfViewModel, parent: EntityRecord?, kind: String) {
    val data = parent?.obj() ?: return
    val film = kind == "roll"
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (film) {
                val entry = vm.filmCatalog.entries.find {
                    it.brand == data.text("filmBrand") && it.name == data.text("filmName")
                }
                if (entry != null) {
                    StockImage(entry, Modifier.size(96.dp, 75.dp))
                    Spacer(Modifier.size(12.dp))
                }
            }
            ScreenHeader(
                title = if (film) data.text("filmInfo") else data.text("title"),
                subtitle = (if (film) listOf("第 ${data.int("index")} 卷", data.text("cameraInfo"), data.text("shotMonth"), data.text("city"))
                    else listOf(data.text("cameraBrand"), data.text("cameraModel"), data.text("city")))
                    .filter { it.isNotBlank() }.joinToString(" · "),
            )
        }
        Spacer(Modifier.height(8.dp))
        if (film) {
            Text(listOf(data.text("filmType"), data.text("scanner")).filter { it.isNotBlank() }.joinToString(" · "),
                color = GsfMuted, style = MaterialTheme.typography.bodySmall)
        }
        data.optionalText("note")?.let { InfoLine("备注", it) }
        Spacer(Modifier.height(12.dp))
        PhotoCacheLegend()
        Spacer(Modifier.height(6.dp))
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun PhotoCacheLegend() {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        CacheLegendItem("已缓存调色图", GsfCyan)
        CacheLegendItem("调色图未缓存", GsfDanger)
        CacheLegendItem("无调色图", GsfAmber)
    }
}

@Composable
private fun CacheLegendItem(label: String, color: Color) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .height(8.dp)
                .aspectRatio(1.32f)
                .clip(RoundedCornerShape(2.dp))
                .background(color),
        )
        Text(
            text = label,
            color = GsfMuted,
            style = MaterialTheme.typography.labelSmall,
        )
    }
}

@Composable
private fun PhotoGridCard(
    vm: GsfViewModel,
    photo: EntityRecord,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val data = photo.obj()
    val hasEdit = data.bool("editAvailable")
    val status by remember(photo.entityType, photo.syncId, hasEdit) {
        vm.editCacheStatus(photo.entityType, photo.syncId, hasEdit)
    }.collectAsStateWithLifecycle(initialValue = EditCacheStatus.Checking)
    val label = if (photo.entityType == "film_photo") {
        data.int("frameNumber")?.toString()?.padStart(2, '0') ?: data.text("displayName").ifBlank { "—" }
    } else {
        data.text("pairingKey").ifBlank { "Photo" }
    }
    val borderColor = when (status) {
        EditCacheStatus.Cached -> GsfCyan.copy(alpha = 0.58f)
        EditCacheStatus.NotCached -> GsfDanger.copy(alpha = 0.58f)
        EditCacheStatus.NoEdit -> GsfAmber.copy(alpha = 0.52f)
        EditCacheStatus.Checking -> GsfBorder.copy(alpha = 0.8f)
    }
    val highlightColor = when (status) {
        EditCacheStatus.Cached -> GsfCyan.copy(alpha = 0.035f)
        EditCacheStatus.NotCached -> GsfDanger.copy(alpha = 0.035f)
        EditCacheStatus.NoEdit -> GsfAmber.copy(alpha = 0.025f)
        EditCacheStatus.Checking -> Color.Transparent
    }
    val statusDescription = when (status) {
        EditCacheStatus.Cached -> "已缓存调色图"
        EditCacheStatus.NotCached -> "调色图未缓存"
        EditCacheStatus.NoEdit -> "无调色图"
        EditCacheStatus.Checking -> "正在确认调色图缓存状态"
    }
    val shape = RoundedCornerShape(3.dp)

    Column(
        modifier = Modifier
            .clip(shape)
            .background(GsfSurface)
            .background(highlightColor)
            .border(1.dp, borderColor, shape)
            .semantics(mergeDescendants = true) {
                contentDescription = "$label，$statusDescription"
            }
            .clickable(enabled = enabled, onClick = onClick),
    ) {
        ThumbnailFor(
            vm = vm,
            type = photo.entityType,
            syncId = photo.syncId,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1.32f),
        )
        Text(
            text = label,
            color = GsfMuted,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 7.dp, vertical = 6.dp),
        )
    }
}
