package com.veggievoice.ai.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.veggievoice.ai.R
import com.veggievoice.ai.data.model.Difficulty
import com.veggievoice.ai.data.model.DishVisualType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

private object DishImageCache {
    private val cache = object : LruCache<String, ImageBitmap>(24) {}

    fun get(key: String): ImageBitmap? = cache.get(key)

    fun put(key: String, bitmap: ImageBitmap) {
        cache.put(key, bitmap)
    }
}

private val demoDishAssetSlugs = mapOf(
    "aloo_tamatar" to "aloo-tamatar",
    "aloo tamatar" to "aloo-tamatar",
    "aloo_gobi" to "aloo-gobi",
    "aloo gobi" to "aloo-gobi",
    "veg_pulao" to "veg-pulao",
    "veg pulao" to "veg-pulao",
    "masala_bhindi" to "masala-bhindi",
    "masala bhindi" to "masala-bhindi",
    "paneer_bhurji" to "paneer-bhurji",
    "paneer bhurji" to "paneer-bhurji",
    "vegetable_upma" to "vegetable-upma",
    "vegetable upma" to "vegetable-upma",
    "upma" to "vegetable-upma",
    "poha" to "poha",
    "mixed_veg_curry" to "mixed-veg-curry",
    "mixed vegetable curry" to "mixed-veg-curry",
    "capsicum_masala" to "capsicum-masala",
    "capsicum masala" to "capsicum-masala",
    "tomato_rice" to "tomato-rice",
    "tomato rice" to "tomato-rice",
    "palak_paneer" to "palak-paneer",
    "palak paneer" to "palak-paneer",
    "dal_tadka" to "dal-tadka",
    "dal tadka" to "dal-tadka",
    "aloo_paratha" to "aloo-paratha",
    "aloo paratha" to "aloo-paratha",
    "masala_maggi" to "masala-maggi",
    "masala maggi" to "masala-maggi",
    "masala maggie" to "masala-maggi"
)

private fun resolveAssetFilename(recipeId: String, recipeName: String): String? {
    val normId = recipeId.trim().lowercase()
    val normName = recipeName.trim().lowercase()

    demoDishAssetSlugs[normId]?.let { return "images/$it.jpg" }
    demoDishAssetSlugs[normName]?.let { return "images/$it.jpg" }

    for ((key, slug) in demoDishAssetSlugs) {
        if (' ' in key && key in normName) {
            return "images/$slug.jpg"
        }
    }

    val slug = normName.replace(Regex("[^a-z0-9]+"), "-").trim('-')
    return if (slug.isNotEmpty()) "images/$slug.jpg" else null
}

private fun decodeSampledBitmap(bytes: ByteArray, maxDimensionPx: Int = 900): ImageBitmap? {
    return try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sampleSize = 1
        while (
            bounds.outWidth / sampleSize > maxDimensionPx ||
            bounds.outHeight / sampleSize > maxDimensionPx
        ) {
            sampleSize *= 2
        }
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)?.asImageBitmap()
    } catch (_: Exception) {
        null
    }
}

private fun loadLocalAssetBitmap(context: Context, assetPath: String): ImageBitmap? {
    DishImageCache.get("asset:$assetPath")?.let { return it }
    return try {
        val bytes = context.assets.open(assetPath).use { it.readBytes() }
        decodeSampledBitmap(bytes)?.also { DishImageCache.put("asset:$assetPath", it) }
    } catch (_: Exception) {
        null
    }
}

private suspend fun loadRemoteImageBitmap(urlString: String): ImageBitmap? {
    DishImageCache.get("url:$urlString")?.let { return it }
    return withContext(Dispatchers.IO) {
        var connection: HttpURLConnection? = null
        try {
            connection = (URL(urlString).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8_000
                readTimeout = 8_000
                instanceFollowRedirects = true
                setRequestProperty(
                    "User-Agent",
                    "VeggieVoiceAI/1.1 (https://github.com/sarthakankolekar-lab/VeggieVoiceAI)"
                )
            }
            if (connection.responseCode in 200..299) {
                val bytes = connection.inputStream.use { it.readBytes() }
                decodeSampledBitmap(bytes)?.also { DishImageCache.put("url:$urlString", it) }
            } else {
                null
            }
        } catch (_: Exception) {
            null
        } finally {
            connection?.disconnect()
        }
    }
}

@DrawableRes
fun DishVisualType.drawableRes(): Int = when (this) {
    DishVisualType.CURRY -> R.drawable.ic_dish_curry
    DishVisualType.RICE -> R.drawable.ic_dish_rice
    DishVisualType.STIR_FRY -> R.drawable.ic_dish_stirfry
    DishVisualType.BREAKFAST -> R.drawable.ic_dish_breakfast
    DishVisualType.PANEER -> R.drawable.ic_dish_paneer
    DishVisualType.DAL -> R.drawable.ic_dish_dal
}

fun DishVisualType.containerTint(): Color = when (this) {
    DishVisualType.CURRY -> Color(0xFFF9ECE2)
    DishVisualType.RICE -> Color(0xFFF6F1E2)
    DishVisualType.STIR_FRY -> Color(0xFFE7F2EA)
    DishVisualType.BREAKFAST -> Color(0xFFFBF3DC)
    DishVisualType.PANEER -> Color(0xFFE5F1E8)
    DishVisualType.DAL -> Color(0xFFFAF0DA)
}

/**
 * Loads a bundled asset image directly (for example, the Welcome screen backdrop).
 */
@Composable
fun BundledAssetImage(
    assetPath: String,
    contentDescription: String,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop
) {
    val context = LocalContext.current
    var bitmap by remember(assetPath) { mutableStateOf(DishImageCache.get("asset:$assetPath")) }

    LaunchedEffect(assetPath) {
        if (bitmap == null) {
            bitmap = withContext(Dispatchers.IO) {
                loadLocalAssetBitmap(context, assetPath)
            }
        }
    }

    val loaded = bitmap
    if (loaded != null) {
        Image(
            bitmap = loaded,
            contentDescription = contentDescription,
            contentScale = contentScale,
            modifier = modifier
        )
    } else {
        Box(modifier = modifier.background(Color(0xFF13261A)))
    }
}

/**
 * Displays real dish photography (bundled local dish assets first, then remote Wikipedia/Commons
 * [imageUrl]), falling back cleanly to the vector dish illustration when offline or unavailable.
 */
@Composable
fun DishIllustration(
    visualType: DishVisualType,
    contentDescription: String,
    modifier: Modifier = Modifier,
    iconSize: Dp = 64.dp,
    cornerRadius: Dp = 16.dp,
    recipeId: String = "",
    recipeName: String = "",
    imageUrl: String? = null
) {
    val context = LocalContext.current
    val resolvedName = recipeName.ifBlank { contentDescription }
    val assetPath = remember(recipeId, resolvedName) {
        resolveAssetFilename(recipeId, resolvedName)
    }
    var loadedBitmap by remember(assetPath, imageUrl) {
        val cached = assetPath?.let { DishImageCache.get("asset:$it") }
            ?: imageUrl?.let { DishImageCache.get("url:$it") }
        mutableStateOf(cached)
    }

    LaunchedEffect(assetPath, imageUrl) {
        if (loadedBitmap != null) return@LaunchedEffect
        val fromAsset = if (assetPath != null) {
            withContext(Dispatchers.IO) { loadLocalAssetBitmap(context, assetPath) }
        } else null

        if (fromAsset != null) {
            loadedBitmap = fromAsset
            return@LaunchedEffect
        }

        if (!imageUrl.isNullOrBlank()) {
            loadedBitmap = loadRemoteImageBitmap(imageUrl)
        }
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(cornerRadius))
            .background(visualType.containerTint()),
        contentAlignment = Alignment.Center
    ) {
        val photo = loadedBitmap
        if (photo != null) {
            Image(
                bitmap = photo,
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Image(
                painter = painterResource(id = visualType.drawableRes()),
                contentDescription = contentDescription,
                modifier = Modifier.size(iconSize)
            )
        }
    }
}

/**
 * Compact badge displaying a clock icon and cooking time.
 */
@Composable
fun CookingTimeBadge(
    minutes: Int,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceVariant
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                painter = painterResource(id = R.drawable.ic_clock),
                contentDescription = null,
                modifier = Modifier.size(14.dp),
                tint = MaterialTheme.colorScheme.primary
            )
            Text(
                text = "$minutes min",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/**
 * Compact pill displaying recipe difficulty with subtle semantic tinting.
 */
@Composable
fun DifficultyBadge(
    difficulty: Difficulty,
    modifier: Modifier = Modifier
) {
    val containerColor = when (difficulty) {
        Difficulty.EASY -> MaterialTheme.colorScheme.primaryContainer
        Difficulty.MEDIUM -> MaterialTheme.colorScheme.tertiaryContainer
        Difficulty.HARD -> MaterialTheme.colorScheme.errorContainer
    }
    val contentColor = when (difficulty) {
        Difficulty.EASY -> MaterialTheme.colorScheme.onPrimaryContainer
        Difficulty.MEDIUM -> MaterialTheme.colorScheme.onTertiaryContainer
        Difficulty.HARD -> MaterialTheme.colorScheme.error
    }

    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = containerColor
    ) {
        Text(
            text = difficulty.label,
            style = MaterialTheme.typography.labelMedium,
            color = contentColor,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
        )
    }
}
