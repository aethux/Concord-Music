// LibraryDoctor.kt
//
// F2: five checks over the library, then an explicit list per check with multi-select and one mass
// action. Nothing happens on its own: every removal is chosen and confirmed.

package com.mochyy.mochymusic.ui.screens.library

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mochyy.mochymusic.LocalDatabase
import com.mochyy.mochymusic.R
import com.mochyy.mochymusic.db.MusicDatabase
import com.mochyy.mochymusic.ui.component.LocalMenuState
import com.mochyy.mochymusic.ui.component.PopupSheetHandle
import com.mochyy.mochymusic.ui.component.PopupSheetState
import com.mochyy.mochymusic.ui.component.TopToaster
import com.mochyy.mochymusic.ui.screens.search.SearchLoadingDots
import com.mochyy.mochymusic.ui.theme.InterFontFamily
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** One row in a doctor list. */
internal data class DoctorItem(
    val id: String,
    val title: String,
    val detail: String? = null,
)

internal enum class DoctorCategory(
    val titleRes: Int,
    val detailRes: Int,
    val actionRes: Int,
) {
    Duplicates(R.string.doctor_duplicates, R.string.doctor_duplicates_detail, R.string.doctor_delete),
    EmptyArtists(R.string.doctor_artists, R.string.doctor_artists_detail, R.string.doctor_delete),
    EmptyAlbums(R.string.doctor_albums, R.string.doctor_albums_detail, R.string.doctor_delete),
    NoLength(R.string.doctor_length, R.string.doctor_length_detail, R.string.doctor_remove_from_library),
    MissingFiles(R.string.doctor_files, R.string.doctor_files_detail, R.string.doctor_delete),
}

internal data class DoctorFinding(
    val category: DoctorCategory,
    val count: Int,
    val examples: List<String>,
)

internal object LibraryDoctor {

    suspend fun run(database: MusicDatabase): List<DoctorFinding> = withContext(Dispatchers.IO) {
        val db = database.openHelper.readableDatabase
        fun count(sql: String): Int = db.query(sql).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
        fun examples(sql: String): List<String> = db.query(sql).use { c ->
            buildList { while (c.moveToNext()) add(c.getString(0).orEmpty()) }
        }
        val found = mutableListOf<DoctorFinding>()
        fun add(category: DoctorCategory, sql: String, examplesSql: String) {
            runCatching {
                val n = count(sql)
                if (n > 0) found += DoctorFinding(category, n, examples(examplesSql))
            }
        }
        add(
            DoctorCategory.NoLength,
            "SELECT COUNT(*) FROM song WHERE inLibrary IS NOT NULL AND (duration IS NULL OR duration <= 0)",
            "SELECT title FROM song WHERE inLibrary IS NOT NULL AND (duration IS NULL OR duration <= 0) LIMIT 3",
        )
        val dup = """
            SELECT lower(s.title) || '|' || lower(a.name)
            FROM song s JOIN song_artist_map m ON m.songId = s.id JOIN artist a ON a.id = m.artistId
            WHERE s.inLibrary IS NOT NULL
            GROUP BY lower(s.title), lower(a.name) HAVING COUNT(DISTINCT s.id) > 1
        """.trimIndent()
        add(
            DoctorCategory.Duplicates,
            "SELECT COUNT(*) FROM ($dup)",
            """
                SELECT s.title FROM song s JOIN song_artist_map m ON m.songId = s.id
                JOIN artist a ON a.id = m.artistId WHERE s.inLibrary IS NOT NULL
                GROUP BY lower(s.title), lower(a.name) HAVING COUNT(DISTINCT s.id) > 1 LIMIT 3
            """.trimIndent(),
        )
        // files: counted in code, the existence of a path is not SQL
        runCatching {
            val uris = examples("SELECT localUri FROM song WHERE localUri IS NOT NULL LIMIT 5000")
            val missing = uris.filter { uri ->
                uri.isNotBlank() && !File(uri.removePrefix("file://")).exists()
            }
            if (missing.isNotEmpty()) {
                found += DoctorFinding(
                    DoctorCategory.MissingFiles,
                    missing.size,
                    missing.take(3).map { it.substringAfterLast('/') },
                )
            }
        }
        add(
            DoctorCategory.EmptyArtists,
            "SELECT COUNT(*) FROM artist WHERE NOT EXISTS (SELECT 1 FROM song_artist_map m WHERE m.artistId = artist.id)",
            "SELECT name FROM artist WHERE NOT EXISTS (SELECT 1 FROM song_artist_map m WHERE m.artistId = artist.id) LIMIT 3",
        )
        add(
            DoctorCategory.EmptyAlbums,
            "SELECT COUNT(*) FROM album WHERE NOT EXISTS (SELECT 1 FROM song s WHERE s.albumId = album.id)",
            "SELECT title FROM album WHERE NOT EXISTS (SELECT 1 FROM song s WHERE s.albumId = album.id) LIMIT 3",
        )
        found
    }

    /** The full list for one category, for the multi-select sheet. */
    suspend fun items(database: MusicDatabase, category: DoctorCategory): List<DoctorItem> =
        withContext(Dispatchers.IO) {
            val db = database.openHelper.readableDatabase
            fun rows(sql: String): List<DoctorItem> = db.query(sql).use { c ->
                buildList {
                    while (c.moveToNext()) {
                        add(DoctorItem(c.getString(0).orEmpty(), c.getString(1).orEmpty(), runCatching { c.getString(2) }.getOrNull()))
                    }
                }
            }
            when (category) {
                DoctorCategory.Duplicates -> rows(
                    """
                    SELECT s.id, s.title, a.name FROM song s
                    JOIN song_artist_map m ON m.songId = s.id JOIN artist a ON a.id = m.artistId
                    WHERE s.inLibrary IS NOT NULL
                      AND (lower(s.title) || '|' || lower(a.name)) IN (
                        SELECT lower(s2.title) || '|' || lower(a2.name) FROM song s2
                        JOIN song_artist_map m2 ON m2.songId = s2.id JOIN artist a2 ON a2.id = m2.artistId
                        WHERE s2.inLibrary IS NOT NULL
                        GROUP BY lower(s2.title), lower(a2.name) HAVING COUNT(DISTINCT s2.id) > 1
                      )
                    ORDER BY lower(s.title), s.id LIMIT 400
                    """.trimIndent(),
                )
                DoctorCategory.NoLength -> rows(
                    "SELECT id, title, NULL FROM song WHERE inLibrary IS NOT NULL AND (duration IS NULL OR duration <= 0) LIMIT 400",
                )
                DoctorCategory.EmptyArtists -> rows(
                    "SELECT id, name, NULL FROM artist WHERE NOT EXISTS (SELECT 1 FROM song_artist_map m WHERE m.artistId = artist.id) ORDER BY name LIMIT 600",
                )
                DoctorCategory.EmptyAlbums -> rows(
                    "SELECT id, title, NULL FROM album WHERE NOT EXISTS (SELECT 1 FROM song s WHERE s.albumId = album.id) ORDER BY title LIMIT 400",
                )
                DoctorCategory.MissingFiles -> rows(
                    "SELECT id, title, localUri FROM song WHERE localUri IS NOT NULL LIMIT 400",
                ).filter { item -> item.detail?.isNotBlank() == true && !File(item.detail.removePrefix("file://")).exists() }
            }
        }

    internal data class Detail(val rows: List<Pair<String, String>>, val otherIds: List<String> = emptyList())

    /** Everything known about one row, for the detail page, plus its duplicate copies. */
    suspend fun details(database: MusicDatabase, category: DoctorCategory, id: String): Detail =
        withContext(Dispatchers.IO) {
            val db = database.openHelper.readableDatabase
            fun one(sql: String, vararg args: String): List<String> = db.query(sql, args).use { c ->
                buildList {
                    while (c.moveToNext()) {
                        add(buildString {
                            for (i in 0 until c.columnCount) {
                                if (i > 0) append("\n")
                                append(c.getColumnName(i)).append(": ").append(c.getString(i) ?: "—")
                            }
                        })
                    }
                }
            }
            var otherIds: List<String> = emptyList()
            val rows: List<Pair<String, String>> = when (category) {
                DoctorCategory.EmptyArtists -> buildList {
                    one("SELECT id, name, thumbnailUrl FROM artist WHERE id = ?", id).forEach { add("Row" to it) }
                    one("SELECT COUNT(*) AS albumLinks FROM album_artist_map WHERE artistId = ?", id).forEach { add("Album links" to it.substringAfter(": ")) }
                    one("SELECT COUNT(*) AS songLinks FROM song_artist_map WHERE artistId = ?", id).forEach { add("Song links" to it.substringAfter(": ")) }
                }
                DoctorCategory.EmptyAlbums -> buildList {
                    one("SELECT id, title, year FROM album WHERE id = ?", id).forEach { add("Row" to it) }
                    one("SELECT COUNT(*) AS songs FROM song WHERE albumId = ?", id).forEach { add("Songs" to it.substringAfter(": ")) }
                    one("SELECT group_concat(a.name, ', ') AS artists FROM album_artist_map m JOIN artist a ON a.id = m.artistId WHERE m.albumId = ?", id)
                        .forEach { add("Artists" to it.substringAfter(": ")) }
                }
                DoctorCategory.Duplicates -> buildList {
                    one(
                        "SELECT s.id, s.title, s.duration, s.source, s.inLibrary, a.name AS artist " +
                            "FROM song s JOIN song_artist_map m ON m.songId = s.id JOIN artist a ON a.id = m.artistId WHERE s.id = ?",
                        id,
                    ).forEach { add("This row" to it) }
                    otherIds = one(
                        "SELECT s.id FROM song s JOIN song_artist_map m ON m.songId = s.id JOIN artist a ON a.id = m.artistId " +
                            "WHERE lower(s.title) = (SELECT lower(title) FROM song WHERE id = ?1) " +
                            "AND lower(a.name) = (SELECT lower(a.name) FROM song_artist_map m2 JOIN artist a ON a.id = m2.artistId WHERE m2.songId = ?1) " +
                            "AND s.id <> ?1",
                        id,
                    ).map { it.substringAfter("id: ") }
                    otherIds.forEachIndexed { index, other -> add("Other copy ${index + 1}" to other) }
                }
                DoctorCategory.NoLength, DoctorCategory.MissingFiles -> buildList {
                    one(
                        "SELECT s.id, s.title, s.duration, s.source, s.localUri, s.inLibrary, a.name AS artist " +
                            "FROM song s LEFT JOIN song_artist_map m ON m.songId = s.id LEFT JOIN artist a ON a.id = m.artistId WHERE s.id = ?",
                        id,
                    ).forEach { add("This row" to it) }
                }
            }
            Detail(rows, otherIds)
        }

    /** Delete one or more song rows outright (no-length rows can be removed or deleted). */
    suspend fun deleteSongs(database: MusicDatabase, ids: List<String>) = withContext(Dispatchers.IO) {
        database.blockingTransaction {
            ids.forEach { id ->
                deleteSongArtistLinksForSong(id)
                deleteSongAlbumLinks(id)
                deleteSongPlaylistLinks(id)
                deleteSongRow(id)
            }
        }
    }

    /** The one mass action for a category, applied to the chosen rows. */
    suspend fun apply(database: MusicDatabase, category: DoctorCategory, ids: List<String>) =
        withContext(Dispatchers.IO) {
            database.blockingTransaction {
                ids.forEach { id ->
                    when (category) {
                        DoctorCategory.Duplicates, DoctorCategory.MissingFiles -> {
                            deleteSongArtistLinksForSong(id)
                            deleteSongAlbumLinks(id)
                            deleteSongPlaylistLinks(id)
                            deleteSongRow(id)
                        }
                        DoctorCategory.NoLength -> clearInLibrary(listOf(id))
                        DoctorCategory.EmptyArtists -> {
                            deleteSongArtistLinks(id)
                            deleteAlbumArtistLinks(id)
                            deleteArtistRow(id)
                        }
                        DoctorCategory.EmptyAlbums -> {
                            deleteAlbumArtistLinksForAlbum(id)
                            deleteAlbumRow(id)
                        }
                    }
                }
            }
        }
}

internal fun PopupSheetState.showLibraryDoctor() {
    showWithHandle {
        LibraryDoctorSheet()
    }
}

@Composable
private fun LibraryDoctorSheet() {
    val database = LocalDatabase.current
    val context = LocalContext.current
    val menuState = LocalMenuState.current
    val findings by produceState<List<DoctorFinding>?>(null) {
        value = runCatching { LibraryDoctor.run(database) }.getOrDefault(emptyList())
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp)
            .padding(top = 8.dp, bottom = 24.dp),
    ) {
        Text(
            text = context.getString(R.string.library_doctor_title),
            color = Color.White,
            fontFamily = InterFontFamily,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = context.getString(R.string.library_doctor_detail),
            color = Color.White.copy(alpha = 0.55f),
            fontFamily = InterFontFamily,
            fontSize = 12.sp,
        )
        Spacer(Modifier.height(14.dp))
        val list = findings
        if (list == null) {
            SearchLoadingDots()
            return@Column
        }
        if (list.isEmpty()) {
            Text(
                text = context.getString(R.string.library_doctor_clean),
                color = Color.White.copy(alpha = 0.8f),
                fontFamily = InterFontFamily,
                fontSize = 14.sp,
            )
            return@Column
        }
        list.forEach { finding ->
            DoctorRow(
                title = context.getString(finding.category.titleRes),
                detail = context.getString(finding.category.detailRes),
                count = finding.count,
                examples = finding.examples,
                onClick = { menuState.showDoctorList(database, finding.category) },
            )
        }
    }
}

@Composable
private fun DoctorRow(
    title: String,
    detail: String,
    count: Int,
    examples: List<String>,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Color.White.copy(alpha = 0.06f))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = title,
                color = Color.White,
                fontFamily = InterFontFamily,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = count.toString(),
                color = Color(0xFFB6F0C8),
                fontFamily = InterFontFamily,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.size(6.dp))
            Icon(
                painter = painterResource(R.drawable.ic_chevron_right),
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.5f),
                modifier = Modifier.size(16.dp),
            )
        }
        Text(
            text = detail,
            color = Color.White.copy(alpha = 0.55f),
            fontFamily = InterFontFamily,
            fontSize = 12.sp,
        )
        if (examples.isNotEmpty()) {
            Text(
                text = examples.joinToString(" · "),
                color = Color.White.copy(alpha = 0.4f),
                fontFamily = InterFontFamily,
                fontSize = 11.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** The full list for a category: tick rows, then one confirmed mass action. */
private fun PopupSheetState.showDoctorList(database: MusicDatabase, category: DoctorCategory): PopupSheetHandle =
    showWithHandle {
        DoctorListSheet(database, category)
    }

@Composable
private fun DoctorListSheet(database: MusicDatabase, category: DoctorCategory) {
    val context = LocalContext.current
    val menuState = LocalMenuState.current
    val scope = rememberCoroutineScope()
    val items by produceState<List<DoctorItem>?>(null, category) {
        value = runCatching { LibraryDoctor.items(database, category) }.getOrDefault(emptyList())
    }
    val selected = remember(category) { mutableStateOf(setOf<String>()) }
    var confirming by remember(category) { mutableStateOf(false) }

    Column(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 20.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp),
        ) {
            Text(
                text = context.getString(category.titleRes),
                color = Color.White,
                fontFamily = InterFontFamily,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            val all = items.orEmpty()
            Text(
                text = context.getString(R.string.doctor_select_all),
                color = Color.White.copy(alpha = 0.7f),
                fontFamily = InterFontFamily,
                fontSize = 12.sp,
                modifier = Modifier
                    .clickable {
                        val every = all.map { it.id }.toSet()
                        selected.value = if (selected.value.size == every.size) emptySet() else every
                    }
                    .padding(6.dp),
            )
        }
        Spacer(Modifier.height(8.dp))
        val list = items
        if (list == null) {
            Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) { SearchLoadingDots() }
        } else {
            LazyColumn(modifier = Modifier.fillMaxWidth().height(360.dp)) {
                items(list, key = { it.id }) { item ->
                    val ticked = item.id in selected.value
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            // the row itself opens the details; the tick is what selects
                            .clickable { menuState.showDoctorDetail(database, category, item.id) }
                            .padding(horizontal = 18.dp, vertical = 10.dp),
                    ) {
                        Icon(
                            painter = painterResource(if (ticked) R.drawable.radio_button_checked else R.drawable.radio_button_unchecked),
                            contentDescription = null,
                            tint = if (ticked) Color(0xFFB6F0C8) else Color.White.copy(alpha = 0.35f),
                            modifier = Modifier
                                .size(18.dp)
                                .clickable {
                                    selected.value = if (ticked) selected.value - item.id else selected.value + item.id
                                },
                        )
                        Spacer(Modifier.size(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = item.title.ifBlank { item.id },
                                color = Color.White,
                                fontFamily = InterFontFamily,
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            item.detail?.takeIf { it.isNotBlank() }?.let {
                                Text(
                                    text = it,
                                    color = Color.White.copy(alpha = 0.45f),
                                    fontFamily = InterFontFamily,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        Icon(
                            painter = painterResource(R.drawable.ic_chevron_right),
                            contentDescription = null,
                            tint = Color.White.copy(alpha = 0.45f),
                            modifier = Modifier
                                .size(16.dp)
                                .clickable { menuState.showDoctorDetail(database, category, item.id) },
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        if (category == DoctorCategory.Duplicates) {
            Text(
                text = stringResource(R.string.doctor_duplicates_note),
                color = Color.White.copy(alpha = 0.55f),
                fontFamily = InterFontFamily,
                fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 18.dp),
            )
            return@Column
        }
        val chosen = selected.value
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .padding(horizontal = 18.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(if (chosen.isEmpty()) Color.White.copy(alpha = 0.08f) else Color(0xFF3A1F22))
                .clickable(enabled = chosen.isNotEmpty()) { confirming = true }
                .padding(vertical = 14.dp),
        ) {
            Text(
                text = context.getString(category.actionRes) + if (chosen.isEmpty()) "" else " (${chosen.size})",
                color = if (chosen.isEmpty()) Color.White.copy(alpha = 0.4f) else Color(0xFFFF8F8F),
                fontFamily = InterFontFamily,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
        if (confirming) {
            Spacer(Modifier.height(10.dp))
            Column(Modifier.padding(horizontal = 18.dp)) {
                Text(
                    text = context.getString(R.string.doctor_confirm, chosen.size),
                    color = Color.White.copy(alpha = 0.75f),
                    fontFamily = InterFontFamily,
                    fontSize = 12.sp,
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    DoctorPill(stringResource(R.string.doctor_cancel), Modifier.weight(1f)) { confirming = false }
                    DoctorPill(stringResource(category.actionRes), Modifier.weight(1f), danger = true) {
                        scope.launch {
                            runCatching { LibraryDoctor.apply(database, category, chosen.toList()) }
                            TopToaster.show(context.getString(R.string.doctor_done, chosen.size))
                            confirming = false
                            selected.value = emptySet()
                        }
                    }
                }
            }
        }
    }
}

private fun PopupSheetState.showDoctorDetail(database: MusicDatabase, category: DoctorCategory, id: String) {
    showWithHandle { DoctorDetailSheet(database, category, id) }
}

@Composable
private fun DoctorDetailSheet(database: MusicDatabase, category: DoctorCategory, id: String) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val detail by produceState<LibraryDoctor.Detail?>(null, id) {
        value = runCatching { LibraryDoctor.details(database, category, id) }.getOrNull()
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp)) {
        val d = detail
        if (d == null) {
            SearchLoadingDots()
            return@Column
        }
        if (d.rows.isEmpty()) {
            Text(stringResource(R.string.library_doctor_clean), color = Color.White.copy(alpha = 0.8f))
            return@Column
        }
        LazyColumn(Modifier.fillMaxWidth().height(300.dp)) {
            items(d.rows) { (label, value) ->
                Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                    Text(label, color = Color.White.copy(alpha = 0.45f), fontFamily = InterFontFamily, fontSize = 11.sp)
                    Text(value, color = Color.White, fontFamily = InterFontFamily, fontSize = 13.sp)
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        // what this row can do, chosen here rather than guessed in the list
        when (category) {
            DoctorCategory.Duplicates -> {
                // these exist in Apple's own library: deleting the row here only lasts until the
                // next sync brings it back, so this is information, not a fix
                Text(
                    text = stringResource(R.string.doctor_duplicates_note),
                    color = Color.White.copy(alpha = 0.6f),
                    fontFamily = InterFontFamily,
                    fontSize = 12.sp,
                )
            }
            DoctorCategory.NoLength -> {
                DoctorPill(stringResource(R.string.doctor_remove_from_library), Modifier.fillMaxWidth()) {
                    scope.launch {
                        LibraryDoctor.apply(database, DoctorCategory.NoLength, listOf(id))
                        TopToaster.show(context.getString(R.string.doctor_done, 1))
                    }
                }
                Spacer(Modifier.height(8.dp))
                DoctorPill(stringResource(R.string.doctor_delete_row), Modifier.fillMaxWidth(), danger = true) {
                    scope.launch {
                        LibraryDoctor.deleteSongs(database, listOf(id))
                        TopToaster.show(context.getString(R.string.doctor_done, 1))
                    }
                }
            }
            DoctorCategory.EmptyArtists -> DoctorPill(stringResource(R.string.doctor_delete_row), Modifier.fillMaxWidth(), danger = true) {
                scope.launch {
                    LibraryDoctor.apply(database, category, listOf(id))
                    TopToaster.show(context.getString(R.string.doctor_done, 1))
                }
            }
            DoctorCategory.EmptyAlbums -> DoctorPill(stringResource(R.string.doctor_delete_row), Modifier.fillMaxWidth(), danger = true) {
                scope.launch {
                    LibraryDoctor.apply(database, category, listOf(id))
                    TopToaster.show(context.getString(R.string.doctor_done, 1))
                }
            }
            DoctorCategory.MissingFiles -> DoctorPill(stringResource(R.string.doctor_delete_row), Modifier.fillMaxWidth(), danger = true) {
                scope.launch {
                    LibraryDoctor.deleteSongs(database, listOf(id))
                    TopToaster.show(context.getString(R.string.doctor_done, 1))
                }
            }
        }
    }
}

@Composable
private fun DoctorPill(text: String, modifier: Modifier = Modifier, danger: Boolean = false, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(if (danger) Color(0xFF5A2A2E) else Color.White.copy(alpha = 0.12f))
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
    ) {
        Text(
            text = text,
            color = if (danger) Color(0xFFFFB0B0) else Color.White,
            fontFamily = InterFontFamily,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}