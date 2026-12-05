package yos.music.player.ui.pages.library.albums

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import yos.music.player.R
import yos.music.player.data.libraries.AlbumPinLibrary
import yos.music.player.data.libraries.MusicLibrary
import yos.music.player.data.libraries.YosMediaItem
import yos.music.player.data.libraries.artistsName
import yos.music.player.data.libraries.defaultArtistsName
import yos.music.player.ui.widgets.basic.ActionItem
import yos.music.player.ui.widgets.basic.ActionSheetBody
import yos.music.player.ui.widgets.basic.ImageQuality
import yos.music.player.ui.widgets.basic.ShadowImage
import yos.music.player.ui.widgets.basic.YosBottomSheetDialog

/** Which line an [AlbumTile] shows under the album name. */
enum class AlbumTileSubtitle { SongCount, Artist }

/**
 * Album artwork with the name and one line of detail under it. Tap opens the album, long
 * press is for the album actions sheet ([AlbumActionSheet]). With [showPinBadge], a pinned
 * album gets a small pin before its name.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AlbumTile(
    albumName: String,
    modifier: Modifier = Modifier,
    subtitle: AlbumTileSubtitle = AlbumTileSubtitle.SongCount,
    showPinBadge: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val songs = MusicLibrary.Album[albumName]
    val isPinned = (showPinBadge || onLongClick != null) && AlbumPinLibrary.isPinned(albumName)
    val longClickLabel = onLongClick?.let {
        stringResource(
            id = if (isPinned) R.string.album_action_unpin else R.string.album_action_pin
        )
    }
    Column(
        modifier
            .combinedClickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() },
                onLongClickLabel = longClickLabel,
                onLongClick = onLongClick,
                onClick = onClick,
            )
    ) {
        ShadowImage(
            dataLambda = { songs.getOrNull(0)?.thumb },
            contentDescription = "",
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 5.dp),
            shadowAlpha = 0f,
            cornerRadius = 7.dp,
            imageQuality = ImageQuality.HIGH
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (showPinBadge && isPinned) {
                Icon(
                    painter = painterResource(id = R.drawable.ic_action_pin),
                    contentDescription = stringResource(id = R.string.page_library_pinned_albums),
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .padding(end = 3.dp)
                        .size(13.dp),
                )
            }
            Text(
                text = albumName,
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.alpha(0.9f)
            )
        }
        Text(
            text = when (subtitle) {
                AlbumTileSubtitle.SongCount ->
                    stringResource(id = R.string.page_library_album_desc, songs.size)
                AlbumTileSubtitle.Artist -> albumArtistName(songs)
            },
            fontSize = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.alpha(0.6f),
            lineHeight = 17.sp
        )
    }
}

/** Album artist of the first song, falling back to its track artists, as on the album page. */
private fun albumArtistName(songs: List<YosMediaItem>): String {
    val first = songs.firstOrNull()
    return first?.albumArtists?.takeIf { it.isNotBlank() }
        ?: first?.artistsName?.takeIf { it.isNotBlank() }
        ?: defaultArtistsName
}

/**
 * Long-press sheet for an album tile. Shows the album and a Pin/Unpin row. Set
 * [target] to an album name to open it, null to close it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlbumActionSheet(target: MutableState<String?>) {
    val albumName = target.value ?: return
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val isPinned = AlbumPinLibrary.isPinned(albumName)

    YosBottomSheetDialog(
        bottomSheetState = sheetState,
        blurred = true,
        onDismissRequest = { target.value = null },
    ) {
        ActionSheetBody(
            header = { AlbumActionSheetHeader(albumName) },
            items = listOf(
                ActionItem(
                    iconRes = if (isPinned) R.drawable.ic_action_unpin else R.drawable.ic_action_pin,
                    label = stringResource(
                        id = if (isPinned) R.string.album_action_unpin else R.string.album_action_pin
                    ),
                    showChevron = false,
                ) {
                    toggleAlbumPin(context, albumName)
                    target.value = null
                },
            ),
        )
        Spacer(Modifier.navigationBarsPadding())
    }
}

/** Pins or unpins [albumName] and shows a confirmation toast. */
fun toggleAlbumPin(context: Context, albumName: String) {
    if (albumName.isBlank()) return
    val pinned = AlbumPinLibrary.toggle(albumName)
    Toast.makeText(
        context,
        context.getString(
            if (pinned) R.string.album_pin_toast else R.string.album_unpin_toast,
            albumName,
        ),
        Toast.LENGTH_SHORT,
    ).show()
}

@Composable
private fun AlbumActionSheetHeader(albumName: String) {
    val songs = MusicLibrary.Album[albumName]
    Row(verticalAlignment = Alignment.CenterVertically) {
        ShadowImage(
            dataLambda = { songs.getOrNull(0)?.thumb },
            contentDescription = "",
            modifier = Modifier.size(56.dp),
            shadowAlpha = 0f,
            cornerRadius = 6.dp,
            imageQuality = ImageQuality.LOW
        )
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = albumName,
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = albumArtistName(songs),
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.alpha(0.6f),
            )
        }
    }
}
