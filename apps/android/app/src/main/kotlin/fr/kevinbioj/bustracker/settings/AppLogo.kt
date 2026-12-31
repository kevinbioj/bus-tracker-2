package fr.kevinbioj.bustracker.settings

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import fr.kevinbioj.bustracker.R

@Composable
fun AppLogo(size: Dp) = Image(painterResource(R.drawable.logo), null, Modifier.size(size).clip(RoundedCornerShape(size * 0.23f)))
