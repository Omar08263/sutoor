package app.sutoor.reader.v2

import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import app.sutoor.reader.R
import app.sutoor.reader.data.Section

/** Maps each library section to its bundled `art_empty_*.webp` illustration. */
fun emptyArtFor(section: Section, filtered: Boolean): Int {
    if (filtered) return R.drawable.art_empty_search
    return when (section) {
        Section.READING_NOW -> R.drawable.art_empty_reading_now
        Section.BOOKS -> R.drawable.art_empty_books
        Section.FAVORITES -> R.drawable.art_empty_favorites
        Section.TO_READ -> R.drawable.art_empty_to_read
        Section.HAVE_READ -> R.drawable.art_empty_have_read
        Section.AUTHORS -> R.drawable.art_empty_authors
        Section.SERIES -> R.drawable.art_empty_series
        Section.COLLECTIONS -> R.drawable.art_empty_collections
        Section.QUOTES -> R.drawable.art_empty_quotes
        Section.DICTIONARY -> R.drawable.art_empty_dictionary
        Section.FORMATS -> R.drawable.art_empty_formats
        Section.LANGUAGES -> R.drawable.art_empty_languages
        Section.FOLDERS -> R.drawable.art_empty_folders
        Section.DOWNLOADS -> R.drawable.art_empty_downloads
        Section.TRASH -> R.drawable.art_empty_trash
    }
}

@Composable
fun IllustratedEmptyBadge(artRes: Int, sizeDp: Int = 148) {
    Box(
        Modifier
            .size(sizeDp.dp)
            .shadow(6.dp, RoundedCornerShape(24.dp))
            .clip(RoundedCornerShape(24.dp))
            .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(24.dp)),
    ) {
        Image(
            painter = painterResource(artRes),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
    }
}
