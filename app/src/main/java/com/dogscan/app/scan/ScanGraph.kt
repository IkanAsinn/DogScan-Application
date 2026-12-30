package com.dogscan.app.scan

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.navigation
import com.dogscan.app.Routes
import com.dogscan.app.data.DocItem

/** Camera, crop, lighting, pages and export. [onFinish] gets the saved PDF, or null when the user left or saved images. */
fun NavGraphBuilder.scanGraph(nav: NavController, onFinish: (DocItem?) -> Unit) =
    navigation(startDestination = "scan/camera", route = Routes.SCAN) { composable("scan/camera") { } }
