package com.veggievoice.ai.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.veggievoice.ai.R
import com.veggievoice.ai.data.model.Difficulty
import com.veggievoice.ai.data.model.DishVisualType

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
 * Clean dish illustration container used across cards and detail headers.
 */
@Composable
fun DishIllustration(
    visualType: DishVisualType,
    contentDescription: String,
    modifier: Modifier = Modifier,
    iconSize: Dp = 64.dp,
    cornerRadius: Dp = 16.dp
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(cornerRadius))
            .background(visualType.containerTint()),
        contentAlignment = Alignment.Center
    ) {
        Image(
            painter = painterResource(id = visualType.drawableRes()),
            contentDescription = contentDescription,
            modifier = Modifier.size(iconSize)
        )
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
