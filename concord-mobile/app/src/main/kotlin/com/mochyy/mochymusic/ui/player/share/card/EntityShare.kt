// EntityShare.kt
//
// F6: a share card for an album, an artist or a playlist. The song share has its own full editor;
// these three don't need lyrics or pages, just a card with the artwork, the name and the app's mark,
// exported as an image with the link attached.

package com.mochyy.mochymusic.ui.player.share.card

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.Icon
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.mochyy.mochymusic.R
import com.mochyy.mochymusic.ui.component.LocalMenuState
import com.mochyy.mochymusic.ui.component.PopupSheetHandle
import com.mochyy.mochymusic.ui.theme.InterFontFamily
import com.mochyy.mochymusic.utils.ComposeToImage
import kotlinx.coroutines.launch

object EntityShare {
    enum class Kind { ALBUM, ARTIST, PLAYLIST }

    data class Target(
        val kind: Kind,
        val title: String,
        val subtitle: String?,
        val artworkUrl: String?,
        val link: String?,
    )

    internal var pending by mutableStateOf<Target?>(null)
        private set

    fun open(target: Target) {
        pending = target
    }

    internal fun close() {
        pending = null
    }
}

@Composable
fun EntityShareHost() {
    val target = EntityShare.pending ?: return
    val menuState = LocalMenuState.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // the card records itself while the sheet is open, so Share exports exactly what is on screen
    val layer = rememberGraphicsLayer()
    // a library album or an Apple artist has no direct URL stored, so the row falls back to a
    // search for it rather than disappearing
    val link = target.link ?: runCatching {
        "https://music.apple.com/search?term=" + java.net.URLEncoder.encode(
            listOfNotNull(target.title, target.subtitle).joinToString(" "),
            "UTF-8",
        )
    }.getOrNull()

    LaunchedEffect(target) {
        val handle = arrayOfNulls<PopupSheetHandle>(1)
        handle[0] = menuState.showWithHandle(onClosed = EntityShare::close) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp).padding(top = 6.dp, bottom = 18.dp)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .drawWithContent {
                            layer.record { this@drawWithContent.drawContent() }
                            drawLayer(layer)
                        },
                ) {
                    ShareCard(target)
                }
                Spacer(Modifier.height(16.dp))
                PillButton(stringResource(R.string.share_card_share)) {
                    scope.launch {
                        val bitmap = runCatching { layer.toImageBitmap() }.getOrNull()?.asAndroidBitmap()
                        if (bitmap != null) {
                            val uri = ComposeToImage.saveBitmapAsFile(
                                context,
                                bitmap,
                                "concord-share-${System.currentTimeMillis()}",
                            )
                            val send = Intent(Intent.ACTION_SEND).apply {
                                type = "image/png"
                                putExtra(Intent.EXTRA_STREAM, uri)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                target.link?.let { putExtra(Intent.EXTRA_TEXT, it) }
                            }
                            context.startActivity(Intent.createChooser(send, null))
                        }
                        handle[0]?.dismiss()
                    }
                }

                // the link as one small card under the share card, the way Apple's own share
                // sheet shows it: tap to share the link, the copy button puts it on the clipboard
                link?.let { link ->
                    Spacer(Modifier.height(12.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color.White.copy(alpha = 0.10f))
                            .clickable {
                                val send = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, link)
                                }
                                context.startActivity(Intent.createChooser(send, null))
                                handle[0]?.dismiss()
                            }
                            .padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
                    ) {
                        Icon(
                            painter = androidx.compose.ui.res.painterResource(R.drawable.link),
                            contentDescription = null,
                            tint = Color.White.copy(alpha = 0.75f),
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.share_card_service),
                                color = Color.White,
                                fontFamily = InterFontFamily,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = link,
                                color = Color.White.copy(alpha = 0.5f),
                                fontFamily = InterFontFamily,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
                                        as android.content.ClipboardManager
                                    clipboard.setPrimaryClip(android.content.ClipData.newPlainText(target.title, link))
                                    com.mochyy.mochymusic.ui.component.TopToaster.show(
                                        text = context.getString(R.string.link_copied),
                                    )
                                    handle[0]?.dismiss()
                                },
                        ) {
                            Icon(
                                painter = androidx.compose.ui.res.painterResource(R.drawable.content_copy),
                                contentDescription = stringResource(R.string.share_card_copy_link),
                                tint = Color.White.copy(alpha = 0.8f),
                                modifier = Modifier.size(17.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ShareCard(target: EntityShare.Target) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(4f / 5f)
            .clip(RoundedCornerShape(24.dp)),
        contentAlignment = Alignment.Center,
    ) {
        if (target.artworkUrl != null) {
            // full-bleed artwork rather than a blurred copy: the blur's edges were what showed as
            // black in the card's rounded corners, and the scrim below already makes the text read
            AsyncImage(
                model = target.artworkUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Box(Modifier.fillMaxSize().background(Color(0xFF1A1A1C)))
        }
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = 0.42f),
                        0.55f to Color.Black.copy(alpha = 0.35f),
                        1f to Color.Black.copy(alpha = 0.82f),
                    ),
                ),
        )
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.padding(horizontal = 26.dp),
        ) {
            if (target.artworkUrl != null) {
                AsyncImage(
                    model = target.artworkUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth(0.62f)
                        .aspectRatio(1f)
                        .clip(RoundedCornerShape(18.dp)),
                )
                Spacer(Modifier.height(20.dp))
            }
            Text(
                text = target.title,
                color = Color.White,
                fontFamily = InterFontFamily,
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            target.subtitle?.takeIf { it.isNotBlank() }?.let {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = it,
                    color = Color.White.copy(alpha = 0.72f),
                    fontFamily = InterFontFamily,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(14.dp))
            Text(
                text = stringResource(R.string.share_card_mark),
                color = Color.White.copy(alpha = 0.55f),
                fontFamily = InterFontFamily,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 2.sp,
            )
        }
    }
}

@Composable
private fun PillButton(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Color.White.copy(alpha = 0.14f))
            .clickable(onClick = onClick)
            .padding(vertical = 15.dp),
    ) {
        Text(
            text = text,
            color = Color.White,
            fontFamily = InterFontFamily,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}