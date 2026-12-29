package com.browntowndev.enclave.feature.history

import androidx.compose.ui.layout.ContentScale
import com.browntowndev.enclave.core.ui.component.LibraryDocumentListRowState
import com.browntowndev.enclave.core.ui.component.LibraryPreviewTileIcon

object HistoryPreviewData {
    val loadedUiState: HistoryUiState =
        HistoryUiState(
            pinnedChats =
                listOf(
                    HistoryChat(
                        id = "preview-pinned-1",
                        name = "Agent planning session",
                        lastMessageDateTime = "Today, 2:30 PM",
                        isPinned = true,
                    ),
                    HistoryChat(
                        id = "preview-pinned-2",
                        name = "Vault migration notes",
                        lastMessageDateTime = "Yesterday",
                        isPinned = true,
                    ),
                ),
            pinnedDocuments =
                listOf(
                    HistoryDocumentUi(
                        id = "preview-doc-1",
                        rowState =
                            LibraryDocumentListRowState(
                                title = "Quarterly report.pdf",
                                metaLine = "PDF · 1.2 MB · Today",
                                previewUri = null,
                                badgeLabel = "PDF",
                                tileIcon = LibraryPreviewTileIcon.DOCUMENT,
                                excerpt = null,
                                contentScale = ContentScale.Fit,
                                textFamily = com.browntowndev.enclave.domain.model.library.LibraryTextFamily.OTHER,
                                showPinBadge = false,
                                isInteractiveHtml = false,
                            ),
                    ),
                ),
            otherChats =
                listOf(
                    HistoryChat(
                        id = "preview-recent-1",
                        name = "Weekend build ideas",
                        lastMessageDateTime = "Mon, 9:14 AM",
                        isPinned = false,
                    ),
                    HistoryChat(
                        id = "preview-recent-2",
                        name = "On-device model benchmarks",
                        lastMessageDateTime = "Sun, 6:02 PM",
                        isPinned = false,
                    ),
                    HistoryChat(
                        id = "preview-recent-3",
                        name = "Studio image batch",
                        lastMessageDateTime = "Sat, 11:48 AM",
                        isPinned = false,
                    ),
                ),
            isLoading = false,
        )

    val loadingUiState: HistoryUiState = HistoryUiState(isLoading = true)
}
