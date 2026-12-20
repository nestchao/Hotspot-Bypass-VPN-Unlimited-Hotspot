package com.example.hotspot_bypass_vpn.ui.guide

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Laptop
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.hotspot_bypass_vpn.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The two paths the guide can show. */
enum class GuideChapter { LAPTOP, PHONE }

/** One animated picture with its caption. */
enum class GuideScene(@StringRes val laptopCaption: Int, @StringRes val phoneCaption: Int = laptopCaption) {
    HOST_TAP(R.string.guide_cap_host),
    COPY(R.string.guide_cap_copy),
    LAPTOP_JOIN(R.string.guide_cap_laptop_join),
    LAPTOP_APP(R.string.guide_cap_laptop_app),
    PHONE_JOIN(R.string.guide_cap_phone_join),
    PHONE_VPN(R.string.guide_cap_phone_vpn),
    FLOW(R.string.guide_cap_flow_laptop, R.string.guide_cap_flow_phone),
    TIPS(R.string.guide_cap_tips);

    @StringRes
    fun caption(chapter: GuideChapter): Int = if (chapter == GuideChapter.LAPTOP) laptopCaption else phoneCaption
}

fun scenesFor(chapter: GuideChapter): List<GuideScene> = when (chapter) {
    GuideChapter.LAPTOP -> listOf(
        GuideScene.HOST_TAP, GuideScene.COPY, GuideScene.LAPTOP_JOIN,
        GuideScene.LAPTOP_APP, GuideScene.FLOW, GuideScene.TIPS
    )
    GuideChapter.PHONE -> listOf(
        GuideScene.HOST_TAP, GuideScene.COPY, GuideScene.PHONE_JOIN,
        GuideScene.PHONE_VPN, GuideScene.FLOW, GuideScene.TIPS
    )
}

/** How long a scene shows before auto-play moves on. Each picture loops about once in this time. */
private const val AUTO_ADVANCE_MS = 6_500L

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GuideScreen(initialChapter: GuideChapter?, onDone: () -> Unit) {
    var chapter by rememberSaveable { mutableStateOf(initialChapter) }

    // From a chapter opened via the chooser, Back returns to the chooser first.
    BackHandler(enabled = chapter != null && initialChapter == null) { chapter = null }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.guide_title)) },
                navigationIcon = {
                    IconButton(onClick = onDone) {
                        Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.guide_skip))
                    }
                },
                actions = {
                    TextButton(onClick = onDone) { Text(stringResource(R.string.guide_skip)) }
                }
            )
        }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            AnimatedContent(
                targetState = chapter,
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                label = "guide-chapter"
            ) { current ->
                if (current == null) {
                    ChapterChooser(onPick = { chapter = it })
                } else {
                    GuidePager(chapter = current, onDone = onDone)
                }
            }
        }
    }
}

@Composable
private fun ChapterChooser(onPick: (GuideChapter) -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(stringResource(R.string.guide_choose_title), style = MaterialTheme.typography.headlineSmall)
        Text(
            stringResource(R.string.guide_choose_body),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        ChapterCard(
            icon = Icons.Filled.Laptop,
            title = stringResource(R.string.guide_laptop),
            body = stringResource(R.string.guide_laptop_body),
            onClick = { onPick(GuideChapter.LAPTOP) }
        )
        ChapterCard(
            icon = Icons.Filled.PhoneAndroid,
            title = stringResource(R.string.guide_phone),
            body = stringResource(R.string.guide_phone_body),
            onClick = { onPick(GuideChapter.PHONE) }
        )
    }
}

@Composable
private fun ChapterCard(icon: ImageVector, title: String, body: String, onClick: () -> Unit) {
    ElevatedCard(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer
        )
    ) {
        Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(40.dp))
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleLarge)
                Text(body, style = MaterialTheme.typography.bodyMedium)
            }
            Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null)
        }
    }
}

@Composable
private fun GuidePager(chapter: GuideChapter, onDone: () -> Unit) {
    val scenes = scenesFor(chapter)
    val pagerState = rememberPagerState(pageCount = { scenes.size })
    val scope = rememberCoroutineScope()
    var playing by rememberSaveable { mutableStateOf(true) }
    val page = pagerState.currentPage
    val isLast = page == scenes.lastIndex

    // Auto-play: move to the next scene after a while; restarts when the user swipes.
    LaunchedEffect(playing, page) {
        if (playing && !isLast) {
            delay(AUTO_ADVANCE_MS)
            pagerState.animateScrollToPage(page + 1)
        }
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp)) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            pageSpacing = 16.dp
        ) { index ->
            val caption = stringResource(scenes[index].caption(chapter))
            Card(
                modifier = Modifier.fillMaxSize().semantics { contentDescription = caption },
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
            ) {
                GuideSceneView(
                    scene = scenes[index],
                    chapter = chapter,
                    playing = playing && index == page,
                    modifier = Modifier.fillMaxSize().padding(16.dp)
                )
            }
        }

        Spacer(Modifier.height(12.dp))
        Text(
            stringResource(R.string.guide_step_of, page + 1, scenes.size),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.fillMaxWidth(),
            textAlign = TextAlign.Center
        )
        AnimatedContent(
            targetState = page,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "caption"
        ) { index ->
            Text(
                stringResource(scenes[index].caption(chapter)),
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp).padding(top = 4.dp)
            )
        }

        StepDots(count = scenes.size, current = page, modifier = Modifier.align(Alignment.CenterHorizontally))
        Spacer(Modifier.height(12.dp))

        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            OutlinedButton(
                onClick = { scope.launch { pagerState.animateScrollToPage(page - 1) } },
                enabled = page > 0
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text(stringResource(R.string.guide_back))
            }

            FilledTonalIconButton(onClick = { playing = !playing }, modifier = Modifier.size(52.dp)) {
                Icon(
                    if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = stringResource(if (playing) R.string.guide_pause else R.string.guide_play)
                )
            }

            Button(onClick = {
                if (isLast) onDone() else scope.launch { pagerState.animateScrollToPage(page + 1) }
            }) {
                Text(stringResource(if (isLast) R.string.guide_done else R.string.guide_next))
                if (!isLast) {
                    Spacer(Modifier.width(4.dp))
                    Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null, modifier = Modifier.size(18.dp))
                }
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun StepDots(count: Int, current: Int, modifier: Modifier = Modifier) {
    Row(modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        repeat(count) { index ->
            val selected = index == current
            val width by animateDpAsState(if (selected) 24.dp else 8.dp, label = "dot-width")
            val color by animateColorAsState(
                if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                label = "dot-color"
            )
            Box(Modifier.height(8.dp).width(width).background(color, CircleShape))
        }
    }
}
