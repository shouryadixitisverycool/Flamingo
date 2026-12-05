package yos.music.player.ui.pages.library.albums

import androidx.compose.animation.AnimatedContentScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import yos.music.player.R
import yos.music.player.data.libraries.AlbumPinLibrary
import yos.music.player.data.libraries.MusicLibrary
import yos.music.player.data.libraries.pinnedFirst
import yos.music.player.data.objects.LibraryObject
import yos.music.player.ui.UI
import yos.music.player.ui.toUI
import yos.music.player.ui.widgets.basic.SearchTextField
import yos.music.player.ui.widgets.basic.Title
import yos.music.player.ui.widgets.basic.TitleWithLazyVerticalGrid
import yos.music.player.ui.widgets.basic.YosWrapper

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun LocalAlbums(
    navController: NavController,
    animatedContentScope: AnimatedContentScope
) {
    Column(
        Modifier
            .fillMaxSize()
    ) {
        // Pinned albums first, then the rest in library order. Both reads are snapshot
        // state, so pinning from the long-press sheet reorders the grid in place.
        val allAlbums = MusicLibrary.albums
        val pinnedAlbums = AlbumPinLibrary.pinnedAlbums
        val albumsList = remember(allAlbums, pinnedAlbums) {
            pinnedFirst(allAlbums, pinnedAlbums)
        }
        val actionSheetTarget = remember { mutableStateOf<String?>(null) }
        AlbumActionSheet(target = actionSheetTarget)

        val searchText = remember("LocalAlbums_searchText") {
            mutableStateOf("")
        }

        if (albumsList.isEmpty()) {
            val message =
                stringResource(
                    id = R.string.tip_no_song
                )
            Title(
                title = stringResource(id = R.string.page_library_albums), onBack = {
                    navController.popBackStack()
                }
            ) {
                item("tip_no_song") {
                    Column(
                        Modifier
                            .fillMaxSize()
                            .padding(horizontal = 20.dp),
                    ) {
                        Text(text = message, fontSize = 18.sp, modifier = Modifier.alpha(0.6f))
                    }
                }
            }
        } else {
            val useSearch = remember { derivedStateOf { searchText.value.isNotEmpty() } }
            val filteredList = remember { mutableStateOf(albumsList) }

            YosWrapper {
                LaunchedEffect(searchText.value, albumsList) {
                    if (!useSearch.value) return@LaunchedEffect
                    val query = searchText.value
                    filteredList.value = withContext(Dispatchers.Default) {
                        albumsList.filter { album -> album.contains(query, ignoreCase = true) }
                    }
                }
            }
            val displayedAlbums = if (useSearch.value) filteredList.value else albumsList

            val keyboardController = LocalSoftwareKeyboardController.current

            TitleWithLazyVerticalGrid(
                title = stringResource(id = R.string.page_library_albums), onBack = {
                    navController.popBackStack()
                },
                stickyContent = {
                    SearchTextField(
                        text = searchText.value,
                        placeholder = stringResource(id = R.string.page_library_search_album),
                        onValueChange = {
                            searchText.value = it
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp)
                            .padding(top = 5.dp, bottom = 12.dp),
                        onSearch = {
                            if (searchText.value.isNotEmpty()) {
                                keyboardController?.hide()
                            }
                        },
                    )
                },
                stickyContentHeight = 61.dp,
            ) {
                itemsIndexed(
                    displayedAlbums,
                    key = { _, album -> album }/*,
                    contentType = { _, _ -> "LocalAlbums_item" }*/
                ) { _, album ->
                    AlbumTile(
                        albumName = album,
                        modifier = Modifier
                            .animateItem(fadeInSpec = null, fadeOutSpec = null)
                            .fillMaxWidth(),
                        showPinBadge = true,
                        onLongClick = { actionSheetTarget.value = album },
                    ) {
                        LibraryObject.setTargetAlbumName(album)
                        navController.toUI(UI.AlbumInfo)
                    }
                }
            }
        }
    }
}
