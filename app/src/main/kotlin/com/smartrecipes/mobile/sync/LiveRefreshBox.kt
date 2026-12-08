package com.smartrecipes.mobile.sync

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.launch

@EntryPoint
@InstallIn(SingletonComponent::class)
interface LiveRefreshEntryPoint {
    fun liveRefresh(): LiveRefresh
}

/**
 * Contenu des écrans partagés avec la famille (Courses, Planning) : « tirer pour actualiser », et
 * mise à jour en direct tant que l'écran est visible ([LiveRefresh.follow], arrêtée en arrière-plan).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LiveRefreshBox(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    if (LocalInspectionMode.current) {
        Box(modifier, content = content)
        return
    }
    val context = LocalContext.current
    val live = remember {
        EntryPointAccessors.fromApplication(context.applicationContext, LiveRefreshEntryPoint::class.java)
            .liveRefresh()
    }
    val refreshing by live.refreshing.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) {
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) { live.follow() }
    }
    PullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = { scope.launch { live.refreshNow() } },
        modifier = modifier,
        content = content
    )
}
