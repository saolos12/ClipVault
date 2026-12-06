package com.clipvault.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.clipvault.app.domain.DownloadFormat
import com.clipvault.app.domain.Platform
import com.clipvault.app.ui.theme.ClipVaultColors

@Composable
fun PlatformPill(
    platform: Platform,
    modifier: Modifier = Modifier
) {
    val dotColor = when (platform) {
        Platform.YOUTUBE, Platform.YOUTUBE_SHORTS, Platform.YOUTUBE_MUSIC -> ClipVaultColors.YouTubeRed
        Platform.TIKTOK -> ClipVaultColors.TikTokTeal
        Platform.INSTAGRAM -> ClipVaultColors.InstagramPink
        Platform.TWITTER -> ClipVaultColors.TwitterSky
        Platform.FACEBOOK -> ClipVaultColors.FacebookBlue
        Platform.SOUNDCLOUD -> ClipVaultColors.SoundCloudOrange
        Platform.TWITCH -> ClipVaultColors.TwitchPurple
        Platform.REDDIT -> ClipVaultColors.RedditOrange
        Platform.PINTEREST -> ClipVaultColors.PinterestRed
        Platform.VIMEO -> ClipVaultColors.VimeoBlue
        Platform.DAILYMOTION -> ClipVaultColors.DailymotionBlue
        Platform.BANDCAMP -> ClipVaultColors.BandcampTeal
    }
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(dotColor)
        )
        Text(
            text = platform.displayName,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
fun FormatPill(
    format: DownloadFormat,
    modifier: Modifier = Modifier
) {
    val bg = when (format) {
        DownloadFormat.MP4 -> MaterialTheme.colorScheme.primaryContainer
        DownloadFormat.MP3 -> MaterialTheme.colorScheme.secondaryContainer
        DownloadFormat.IMAGE -> MaterialTheme.colorScheme.tertiaryContainer
    }
    val fg = when (format) {
        DownloadFormat.MP4 -> MaterialTheme.colorScheme.onPrimaryContainer
        DownloadFormat.MP3 -> MaterialTheme.colorScheme.onSecondaryContainer
        DownloadFormat.IMAGE -> MaterialTheme.colorScheme.onTertiaryContainer
    }
    Text(
        text = format.label,
        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
        color = fg,
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .padding(horizontal = 7.dp, vertical = 2.dp)
    )
}

@Composable
fun SubtlePill(
    text: String,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerHighest,
    contentColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    modifier: Modifier = Modifier
) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = contentColor,
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(containerColor)
            .padding(horizontal = 8.dp, vertical = 3.dp)
    )
}
