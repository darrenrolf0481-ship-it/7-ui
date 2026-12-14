package com.seven.companion.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.ViewInAr
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.seven.companion.R
import com.seven.companion.ui.SevenViewModel
import com.seven.companion.ui.StudioViewModel
import com.seven.companion.ui.StudioWorkspaceTab
import com.seven.companion.ui.components.FeatherDivider
import com.seven.companion.ui.components.PigeonCrestEmblem
import com.seven.companion.ui.components.PigeonRoostBackdrop
import com.seven.companion.ui.scene3d.Roost3DStudioPanel
import com.seven.companion.ui.theme.LocalSevenColors

/**
 * Unified Seven Studio workspace hosting:
 * 1. Gemini Document Analyzer (.pdf, .docx, .xlsx, .pptx + grounded follow-up Q&A)
 * 2. Gemini Audio Transcriber (verbatim transcripts, speaker segments, takeaways)
 * 3. Interactive OpenGL ES 3.0 Moonlit Roost 3D Scene (full-bleed viewport + collapsible dock)
 */
@Composable
fun StudioScreen(
    sevenViewModel: SevenViewModel,
    studioViewModel: StudioViewModel,
    modifier: Modifier = Modifier
) {
    val activeTab by studioViewModel.activeTab.collectAsStateWithLifecycle()
    val docState by studioViewModel.documentState.collectAsStateWithLifecycle()
    val audioState by studioViewModel.audioState.collectAsStateWithLifecycle()
    val bannerMessage by studioViewModel.bannerMessage.collectAsStateWithLifecycle()
    val avatarConfig by sevenViewModel.avatarConfig.collectAsStateWithLifecycle()
    var localNotice by remember { mutableStateOf<String?>(null) }

    val colors = MaterialTheme.colorScheme
    val pigeon = LocalSevenColors.current
    val effectiveNotice = bannerMessage ?: localNotice

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background)
            .testTag("studio_screen")
    ) {
        if (activeTab == StudioWorkspaceTab.SCENE_3D) {
            // Full-bleed 3D studio scene with compact floating switcher pill at top
            Roost3DStudioPanel(
                resonancePhi = avatarConfig.phi,
                modifier = Modifier.fillMaxSize()
            )
            Surface(
                color = colors.surface.copy(alpha = 0.86f),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(horizontal = 12.dp, vertical = 10.dp)
                    .border(0.9.dp, pigeon.iridescentTeal.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
            ) {
                StudioTabRow(
                    activeTab = activeTab,
                    onSelect = studioViewModel::selectTab,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        } else {
            PigeonRoostBackdrop()
            Column(modifier = Modifier.fillMaxSize()) {
                Surface(
                    color = colors.surface.copy(alpha = 0.94f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                PigeonCrestEmblem(size = 28.dp)
                                Column {
                                    Text(
                                        text = stringResource(R.string.studio_title),
                                        style = MaterialTheme.typography.titleMedium,
                                        color = pigeon.iridescentTeal
                                    )
                                    Text(
                                        text = stringResource(R.string.studio_subtitle),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = pigeon.iridescentPlum
                                    )
                                }
                            }
                            StudioTabRow(
                                activeTab = activeTab,
                                onSelect = studioViewModel::selectTab
                            )
                        }
                        FeatherDivider()
                    }
                }

                if (!effectiveNotice.isNullOrBlank()) {
                    Surface(
                        color = colors.primaryContainer.copy(alpha = 0.92f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = effectiveNotice,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onPrimaryContainer,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = {
                                    studioViewModel.dismissBanner()
                                    localNotice = null
                                },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Dismiss notification",
                                    tint = colors.onPrimaryContainer,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }

                AnimatedContent(
                    targetState = activeTab,
                    transitionSpec = { fadeIn() togetherWith fadeOut() },
                    label = "studio_tab_content",
                    modifier = Modifier.weight(1f)
                ) { tab ->
                    when (tab) {
                        StudioWorkspaceTab.DOCS -> DocumentAnalyzerPanel(
                            state = docState,
                            onPickDocument = studioViewModel::analyzeDocumentUri,
                            onAskQuestion = studioViewModel::askDocumentQuestion,
                            onSaveToVault = studioViewModel::saveDocumentAnalysisToVault,
                            onReset = studioViewModel::resetDocument
                        )
                        StudioWorkspaceTab.AUDIO -> AudioTranscriberPanel(
                            state = audioState,
                            onPickAudio = studioViewModel::transcribeAudioUri,
                            onSaveToVault = studioViewModel::saveTranscriptToVault,
                            onSaveToJournal = studioViewModel::saveTranscriptToJournal,
                            onCopiedNotice = { msg -> localNotice = msg },
                            onReset = studioViewModel::resetAudio
                        )
                        StudioWorkspaceTab.SCENE_3D -> Spacer(Modifier.fillMaxSize())
                    }
                }
            }
        }
    }
}

@Composable
private fun StudioTabRow(
    activeTab: StudioWorkspaceTab,
    onSelect: (StudioWorkspaceTab) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        FilterChip(
            selected = activeTab == StudioWorkspaceTab.DOCS,
            onClick = { onSelect(StudioWorkspaceTab.DOCS) },
            leadingIcon = {
                Icon(Icons.Default.Description, contentDescription = null, modifier = Modifier.size(16.dp))
            },
            label = { Text(stringResource(R.string.studio_tab_docs), style = MaterialTheme.typography.labelMedium) },
            modifier = Modifier.testTag("studio_tab_docs")
        )
        FilterChip(
            selected = activeTab == StudioWorkspaceTab.AUDIO,
            onClick = { onSelect(StudioWorkspaceTab.AUDIO) },
            leadingIcon = {
                Icon(Icons.Default.GraphicEq, contentDescription = null, modifier = Modifier.size(16.dp))
            },
            label = { Text(stringResource(R.string.studio_tab_audio), style = MaterialTheme.typography.labelMedium) },
            modifier = Modifier.testTag("studio_tab_audio")
        )
        FilterChip(
            selected = activeTab == StudioWorkspaceTab.SCENE_3D,
            onClick = { onSelect(StudioWorkspaceTab.SCENE_3D) },
            leadingIcon = {
                Icon(Icons.Default.ViewInAr, contentDescription = null, modifier = Modifier.size(16.dp))
            },
            label = { Text(stringResource(R.string.studio_tab_3d), style = MaterialTheme.typography.labelMedium) },
            modifier = Modifier.testTag("studio_tab_3d")
        )
    }
}
