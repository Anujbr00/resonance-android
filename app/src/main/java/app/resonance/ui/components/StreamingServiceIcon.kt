package app.resonance.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import app.resonance.R
import app.resonance.data.songdetails.StreamingService

@DrawableRes
fun StreamingService.iconRes(): Int = when (this) {
    StreamingService.SPOTIFY -> R.drawable.ic_stream_spotify
    StreamingService.YOUTUBE_MUSIC -> R.drawable.ic_stream_youtubemusic
    StreamingService.APPLE_MUSIC -> R.drawable.ic_stream_applemusic
    StreamingService.TIDAL -> R.drawable.ic_stream_tidal
    StreamingService.AMAZON_MUSIC -> R.drawable.ic_stream_amazonmusic
    StreamingService.QOBUZ -> R.drawable.ic_stream_qobuz
    StreamingService.JIOSAAVN -> R.drawable.ic_stream_jiosaavn
}

/** Brand app icon for a streaming service. Decorative by default. */
@Composable
fun StreamingServiceIcon(
    service: StreamingService,
    modifier: Modifier = Modifier,
    contentDescription: String? = null
) {
    Image(
        painter = painterResource(service.iconRes()),
        contentDescription = contentDescription,
        modifier = modifier.clip(RoundedCornerShape(8.dp))
    )
}
