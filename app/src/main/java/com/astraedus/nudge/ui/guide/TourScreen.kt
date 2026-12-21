package com.astraedus.nudge.ui.guide

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.astraedus.nudge.R
import kotlinx.coroutines.launch

/**
 * The tour's buttons, as string resources, shared with the scripts' contract test: the setup walks
 * tap the English of [SKIP] ("Skip"), so it must not change without them.
 */
object TourLabels {
    @StringRes val SKIP = R.string.common_skip
    @StringRes val NEXT = R.string.common_next
    @StringRes val DONE = R.string.common_done
    @StringRes val PICK_APPS = R.string.tour_pick_my_apps
}

/**
 * The tour: [GuideContent.tour], one page at a time.
 *
 * Shown once at the end of first-run setup ([firstRun] true), where the last page offers
 * [onPickApps], and replayed from Settings > How Nudge works, where it ends with Done. [onDone] is
 * Skip and Done. Nothing here reads or writes a setting: leaving at any point
 * loses nothing.
 */
@Composable
fun TourScreen(
    firstRun: Boolean,
    onDone: () -> Unit,
    onPickApps: () -> Unit = onDone,
    initialPage: Int = 0
) {
    val pages = GuideContent.tour
    val pagerState = rememberPagerState(initialPage = initialPage, pageCount = { pages.size })
    val scope = rememberCoroutineScope()
    val isLast = pagerState.currentPage == pages.lastIndex
    // A phone on its side: the height goes to the page, not to the space around the button.
    val short = LocalConfiguration.current.screenHeightDp < 480

    // Back steps to the previous page. On the first page it is not handled here, so it does what
    // back did before on that screen.
    BackHandler(enabled = pagerState.currentPage > 0) {
        scope.launch { pagerState.animateScrollToPage(pagerState.currentPage - 1) }
    }

    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.End
            ) {
                // On every page, the last one included: at the end of setup the main button
                // there goes to the app list, and this is the way to say "not now".
                TextButton(onClick = onDone) {
                    Text(stringResource(TourLabels.SKIP))
                }
            }

            HorizontalPager(
                state = pagerState,
                modifier = Modifier.weight(1f)
            ) { index ->
                TourPageBody(pages[index])
            }

            PageDots(count = pages.size, current = pagerState.currentPage)

            Button(
                onClick = {
                    when {
                        !isLast -> scope.launch {
                            pagerState.animateScrollToPage(pagerState.currentPage + 1)
                        }
                        firstRun -> onPickApps()
                        else -> onDone()
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = 24.dp,
                        end = 24.dp,
                        top = if (short) 8.dp else 20.dp,
                        bottom = if (short) 8.dp else 24.dp
                    )
            ) {
                Text(
                    stringResource(
                        when {
                            !isLast -> TourLabels.NEXT
                            firstRun -> TourLabels.PICK_APPS
                            else -> TourLabels.DONE
                        }
                    )
                )
            }
        }
    }
}

/**
 * One page: picture, title, sentence. Upright they stack, centred when they fit and scrolling when
 * they do not (large font, a small phone). On its side the phone has no height for a stack, so the
 * picture goes on the left and the words on the right.
 *
 * Clipped to its own box: a page taller than its slot scrolls inside it and must not draw over
 * the dots and the button below.
 */
@Composable
fun TourPageBody(page: TourPage) {
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .clipToBounds()
    ) {
        if (maxWidth > maxHeight) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .heightIn(min = maxHeight)
                    .padding(horizontal = 24.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(32.dp)
            ) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    TourPictureBox(page.picture, modifier = Modifier.widthIn(max = 320.dp))
                }
                Column(Modifier.weight(1f)) {
                    TourPageWords(page, TextAlign.Start)
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .heightIn(min = maxHeight)
                    .padding(horizontal = 24.dp, vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                TourPictureBox(page.picture, modifier = Modifier.widthIn(max = 360.dp))
                Spacer(Modifier.height(36.dp))
                TourPageWords(page, TextAlign.Center)
            }
        }
    }
}

@Composable
private fun TourPageWords(page: TourPage, align: TextAlign) {
    Text(
        stringResource(page.title),
        style = MaterialTheme.typography.headlineSmall,
        fontWeight = FontWeight.SemiBold,
        textAlign = align,
        modifier = Modifier.semantics { heading() }
    )
    Spacer(Modifier.height(12.dp))
    Text(
        stringResource(page.body),
        style = MaterialTheme.typography.bodyLarge,
        textAlign = align,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.widthIn(max = 360.dp)
    )
}

@Composable
private fun PageDots(count: Int, current: Int) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clearAndSetSemantics { },
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        repeat(count) { index ->
            val selected = index == current
            val width by animateDpAsState(if (selected) 24.dp else 8.dp, label = "tourDot")
            Box(
                Modifier
                    .padding(horizontal = 4.dp)
                    .height(8.dp)
                    .width(width)
                    .background(
                        if (selected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.outlineVariant
                        },
                        CircleShape
                    )
            )
        }
    }
}
