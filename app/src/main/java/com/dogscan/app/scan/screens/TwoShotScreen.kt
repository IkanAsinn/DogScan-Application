package com.dogscan.app.scan.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dogscan.app.R
import com.dogscan.app.ui.DogColors
import com.dogscan.app.ui.DogShapes
import com.dogscan.app.ui.PrimaryButton
import com.dogscan.app.ui.ScreenHeader
import com.dogscan.app.ui.SecondaryButton

@Composable
fun TwoShotScreen(
    off: ImageBitmap?, on: ImageBitmap?, merged: ImageBitmap?, failed: Boolean, usable: Boolean,
    onRetake: () -> Unit, onUse: () -> Unit,
) = Column(Modifier.fillMaxSize().background(DogColors.Dark).navigationBarsPadding()) {
    ScreenHeader(stringResource(R.string.scan_two_title), stringResource(R.string.scan_two_subtitle), onRetake, dark = true)
    Column(
        Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Shot(off, R.string.scan_two_off, R.string.scan_two_off_note, Modifier.weight(1f))
            Shot(on, R.string.scan_two_on, R.string.scan_two_on_note, Modifier.weight(1f))
        }
        Row(
            Modifier.fillMaxWidth().clip(DogShapes.Main).background(PanelDark).padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!failed) Picture(merged, stringResource(R.string.scan_two_merged_picture), Modifier.width(150.dp).aspectRatio(.75f))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    stringResource(if (failed) R.string.scan_two_failed else R.string.scan_two_merged),
                    color = DogColors.Yellow, fontSize = 18.sp, fontWeight = FontWeight.Bold,
                )
                Text(
                    stringResource(if (failed) R.string.scan_two_failed_note else R.string.scan_two_merged_note),
                    color = Color(0xFFD4DAE1), fontSize = 14.sp,
                )
            }
        }
    }
    Row(Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 24.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        SecondaryButton(stringResource(R.string.scan_retake), onRetake, container = DogColors.DarkButton)
        PrimaryButton(
            stringResource(if (failed) R.string.scan_two_use_first else R.string.scan_two_use), onUse, Modifier.weight(1f),
            enabled = usable && (failed || merged != null),
        )
    }
}

@Composable
private fun Shot(picture: ImageBitmap?, name: Int, note: Int, modifier: Modifier) =
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Picture(picture, stringResource(name), Modifier.fillMaxWidth().aspectRatio(.8f))
        Column {
            Text(stringResource(name), color = Color.White, fontWeight = FontWeight.Bold)
            Text(stringResource(note), color = DogColors.DarkMuted, fontSize = 13.sp)
        }
    }
