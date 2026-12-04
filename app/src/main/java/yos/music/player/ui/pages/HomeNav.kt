package yos.music.player.ui.pages

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.NavController
import kotlinx.coroutines.delay
import yos.music.player.R
import yos.music.player.data.models.ImageViewModel
import yos.music.player.ui.pages.library.Library
import yos.music.player.ui.widgets.basic.YosWrapper

@Composable
fun HomeNav(
    navController: NavController,
    pagerState: PagerState,
    imageViewModel: ImageViewModel,
    nowPageOnChanged: (String) -> Unit
) =
    YosWrapper {
        val context = LocalContext.current
        val home = context.getString(R.string.page_home_title)
        val library = context.getString(R.string.page_library_title)
        val stats = context.getString(R.string.page_stats_title)

        // Keep initial cold-start composition focused on the visible page, then
        // keep all 3 tabs warm so subsequent tab switches are instantaneous.
        var keepAllTabsAlive by remember { mutableStateOf(false) }

        YosWrapper {
            LaunchedEffect(Unit) {
                withFrameNanos {}
                delay(180L)
                keepAllTabsAlive = true
            }
            LaunchedEffect(pagerState) {
                nowPageOnChanged(
                    when (pagerState.currentPage) {
                    0 -> home
                    1 -> library
                    2 -> stats
                    else -> home
                    }
                )
            }
        }

        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize(),
            beyondViewportPageCount = if (keepAllTabsAlive) 2 else 0,
            key = { page -> page },
            userScrollEnabled = false
        ) { page ->
            when (page) {
                0 -> Home(navController, imageViewModel)
                1 -> Library(navController)
                2 -> Stats(navController)
            }
        }
    }
