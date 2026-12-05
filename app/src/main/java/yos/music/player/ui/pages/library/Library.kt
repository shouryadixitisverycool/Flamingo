package yos.music.player.ui.pages.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import yos.music.player.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import yos.music.player.data.libraries.MusicLibrary
import yos.music.player.data.libraries.MusicLibrary.songs
import yos.music.player.data.libraries.SettingsLibrary
import yos.music.player.data.libraries.SettingsLibrary.EnableDescending
import yos.music.player.data.libraries.SettingsLibrary.SongSort
import yos.music.player.data.objects.LibraryObject
import yos.music.player.ui.UI
import yos.music.player.ui.pages.library.albums.AlbumActionSheet
import yos.music.player.ui.pages.library.albums.AlbumTile
import yos.music.player.ui.pages.library.albums.AlbumTileSubtitle
import yos.music.player.ui.toUI
import yos.music.player.ui.widgets.basic.ProfileButton
import yos.music.player.ui.widgets.basic.Title
import yos.music.player.ui.widgets.basic.YosWrapper

private val LibraryHorizontalPadding = 18.dp
private val LibraryGridSpacing = 14.dp
private val LibraryMinTileWidth = 160.dp
private val PinnedTileWidth = 150.dp

// Recently Added shows this many albums at most, rounded down to whole rows.
private const val RecentlyAddedMaxAlbums = 24

@Composable
fun Library(navController: NavController) {
    // Pre-sort the Songs list off the main thread so NormalMusic finds it in
    // SongSortCache instead of sorting during the navigation transition.
    val allSongs = songs
    val songSort = SongSort
    val descending = EnableDescending
    val separators = SettingsLibrary.ArtistSplitSeparators
    LaunchedEffect(allSongs, songSort, descending, separators) {
        withContext(Dispatchers.Default) {
            SongSortCache.sorted(allSongs, songSort, descending, separators)
        }
    }

    val pinnedAlbums = MusicLibrary.pinnedAlbums
    val columns = libraryGridColumns()
    val allRecent = MusicLibrary.albumsByDateAdded
    val recentlyAdded = remember(allRecent, columns) {
        allRecent
            .take(RecentlyAddedMaxAlbums / columns * columns)
            .chunked(columns)
    }

    val actionSheetTarget = remember { mutableStateOf<String?>(null) }
    AlbumActionSheet(target = actionSheetTarget)

    val openAlbum: (String) -> Unit = { album ->
        LibraryObject.setTargetAlbumName(album)
        navController.toUI(UI.AlbumInfo)
    }

    Column(
        Modifier
            .fillMaxSize()
    ) {
        Title(
            title = stringResource(id = R.string.page_library_title),
            rightIconContent = {
                ProfileButton { navController.toUI(UI.Settings.Main) }
            }
        ) {
            if (pinnedAlbums.isNotEmpty()) {
                item("Library_pinned_header") {
                    LibrarySectionHeader(
                        title = stringResource(id = R.string.page_library_pinned_albums),
                        topPadding = 4.dp,
                    )
                }
                item("Library_pinned_row") {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = LibraryHorizontalPadding),
                        horizontalArrangement = Arrangement.spacedBy(LibraryGridSpacing),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 16.dp),
                    ) {
                        items(pinnedAlbums, key = { it }) { album ->
                            AlbumTile(
                                albumName = album,
                                subtitle = AlbumTileSubtitle.Artist,
                                modifier = Modifier
                                    .animateItem(fadeInSpec = null, fadeOutSpec = null)
                                    .width(PinnedTileWidth),
                                onLongClick = { actionSheetTarget.value = album },
                            ) { openAlbum(album) }
                        }
                    }
                }
            }

            item("Library") {
                Column(
                    Modifier
                        .fillMaxSize(),
                ) {
                    SmallLabelItem(
                        icon = painterResource(id = R.drawable.ic_library_link_icon_playlists),
                        label = stringResource(
                            id = R.string.page_library_playlists
                        )
                    ) {
                        navController.toUI(UI.PlayLists)
                    }
                    LibraryDivider()
                    SmallLabelItem(
                        icon = painterResource(id = R.drawable.ic_library_link_icon_artists),
                        label = stringResource(
                            id = R.string.page_library_artists
                        )
                    ) {
                        navController.toUI(UI.LocalArtists)
                    }
                    LibraryDivider()
                    SmallLabelItem(
                        icon = painterResource(id = R.drawable.ic_library_link_icon_album),
                        label = stringResource(
                            id = R.string.page_library_albums
                        )
                    ) {
                        navController.toUI(UI.LocalAlbums)
                    }
                    LibraryDivider()

                    YosWrapper {
                        val targetTitle = stringResource(
                            id = R.string.page_library_songs
                        )
                        val targetList = songs
                        SmallLabelItem(
                            icon = painterResource(id = R.drawable.ic_library_link_icon_songs),
                            label = targetTitle
                        ) {
                            LibraryObject.setTargetListWithTitle(targetTitle, targetList)
                            navController.toUI(UI.NormalMusic)
                        }
                    }

                    LibraryDivider()
                }
            }

            if (recentlyAdded.isNotEmpty()) {
                item("Library_recent_header") {
                    LibrarySectionHeader(
                        title = stringResource(id = R.string.page_library_recently_added),
                        topPadding = 26.dp,
                    )
                }
                itemsIndexed(
                    recentlyAdded,
                    key = { index, _ -> "Library_recent_row_$index" },
                ) { _, row ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(LibraryGridSpacing),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = LibraryHorizontalPadding)
                            .padding(bottom = 18.dp),
                    ) {
                        row.forEach { album ->
                            AlbumTile(
                                albumName = album,
                                subtitle = AlbumTileSubtitle.Artist,
                                modifier = Modifier.weight(1f),
                                onLongClick = { actionSheetTarget.value = album },
                            ) { openAlbum(album) }
                        }
                        // Keep tiles the same width when the last row is short.
                        repeat(columns - row.size) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

/** Two columns on phones, more on wide screens so tiles stay about phone-sized. */
@Composable
private fun libraryGridColumns(): Int {
    val widthDp = LocalConfiguration.current.screenWidthDp.dp
    val usable = widthDp - LibraryHorizontalPadding * 2 + LibraryGridSpacing
    return (usable / (LibraryMinTileWidth + LibraryGridSpacing)).toInt().coerceIn(2, 6)
}

@Composable
private fun LibrarySectionHeader(title: String, topPadding: Dp) {
    Text(
        text = title,
        fontSize = 22.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier
            .fillMaxWidth()
            .semantics { heading() }
            .padding(horizontal = LibraryHorizontalPadding)
            .padding(top = topPadding, bottom = 10.dp),
    )
}
