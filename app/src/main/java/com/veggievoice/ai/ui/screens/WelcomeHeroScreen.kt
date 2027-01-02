package com.veggievoice.ai.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.veggievoice.ai.R
import com.veggievoice.ai.ui.components.BundledAssetImage

/**
 * Full-bleed food hero welcome screen inspired by mobile culinary assistants.
 * Uses a clean visual scrim for >=4.5:1 text contrast and a single static emerald CTA.
 */
@Composable
fun WelcomeHeroScreen(
    onGetStarted: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accentGreen = Color(0xFF42C274)
    val buttonGreen = Color(0xFF28B463)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF101914))
    ) {
        BundledAssetImage(
            assetPath = "images/aloo-paratha.jpg",
            contentDescription = "Fresh homemade Aloo Paratha",
            modifier = Modifier.fillMaxSize()
        )

        // Vertical gradient scrim for legibility across bright & dark food photography
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to Color(0x66080E0B),
                        0.42f to Color(0x40080E0B),
                        0.72f to Color(0xCC0A110E),
                        1.0f to Color(0xF50A110E)
                    )
                )
        )

        // Top floating frosted pill badge
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(top = 20.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                shape = RoundedCornerShape(50),
                color = Color(0x40FFFFFF),
                modifier = Modifier.border(
                    width = 1.dp,
                    color = Color(0x4DFFFFFF),
                    shape = RoundedCornerShape(50)
                )
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_veggie_logo),
                        contentDescription = null,
                        tint = accentGreen,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "VeggieVoice AI",
                        style = MaterialTheme.typography.labelLarge.copy(
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 0.3.sp
                        )
                    )
                }
            }
        }

        // Bottom Hero Copy + Primary CTA
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 28.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = buildAnnotatedString {
                    withStyle(SpanStyle(color = Color.White)) {
                        append("Find & Cook Your Meal Idea ")
                    }
                    withStyle(SpanStyle(color = accentGreen)) {
                        append("By Voice")
                    }
                },
                style = MaterialTheme.typography.headlineLarge.copy(
                    fontSize = 32.sp,
                    lineHeight = 38.sp,
                    fontWeight = FontWeight.ExtraBold
                ),
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(12.dp))

            Text(
                text = "Discover tasty Indian vegetarian recipes from your kitchen ingredients and cook hands-free step by step.",
                style = MaterialTheme.typography.bodyMedium.copy(
                    color = Color(0xFFE2ECE6),
                    lineHeight = 22.sp
                ),
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(26.dp))

            Button(
                onClick = onGetStarted,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp),
                shape = RoundedCornerShape(50),
                colors = ButtonDefaults.buttonColors(
                    containerColor = buttonGreen,
                    contentColor = Color.White
                ),
                elevation = ButtonDefaults.buttonElevation(
                    defaultElevation = 4.dp,
                    pressedElevation = 1.dp
                )
            ) {
                Text(
                    text = "Get Started",
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                )
            }
        }
    }
}
