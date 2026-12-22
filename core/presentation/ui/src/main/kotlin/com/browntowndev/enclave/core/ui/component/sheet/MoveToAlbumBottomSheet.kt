package com.browntowndev.enclave.core.ui.component.sheet

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.dialog.AddAlbumDialog
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveAlbumSelectionRow
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveModalBottomSheet
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSectionHeader
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSheetHeader
import com.browntowndev.enclave.core.ui.model.AlbumSelectionItem

// ENC-943 (LongParameterList, 6 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MoveToAlbumBottomSheet(
    albums: List<AlbumSelectionItem>,
    onDismiss: () -> Unit,
    onMoveToAlbum: (String) -> Unit,
    onAddAlbum: (String) -> Unit,
    modifier: Modifier = Modifier,
    title: String = "Save to Album",
) {
    var isAddingNewAlbum by remember { mutableStateOf(false) }

    EnclaveModalBottomSheet(
        onDismissRequest = onDismiss,
        modifier = modifier,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            EnclaveSheetHeader(
                title = title,
                onDismiss = onDismiss,
            )

            LazyColumn(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                contentPadding = PaddingValues(bottom = 8.dp),
            ) {
                item {
                    EnclavePrimaryButton(
                        text = "Create New Album",
                        icon = Icons.Default.Add,
                        onClick = { isAddingNewAlbum = true },
                        modifier = Modifier.padding(bottom = 4.dp),
                    )
                }

                if (albums.isNotEmpty()) {
                    item {
                        EnclaveSectionHeader(text = "Existing Albums")
                    }
                }

                items(
                    items = albums,
                    key = { album -> album.id },
                    contentType = { "album_selection_row" },
                ) { album ->
                    EnclaveAlbumSelectionRow(
                        name = album.name,
                        itemCount = album.itemCount,
                        coverUri = album.coverUri,
                        coverMediaType = album.coverMediaType,
                        onClick = { onMoveToAlbum(album.id) },
                    )
                }
            }
        }
    }

    if (isAddingNewAlbum) {
        AddAlbumDialog(
            onDismiss = { isAddingNewAlbum = false },
            onConfirm = { name ->
                onAddAlbum(name)
                isAddingNewAlbum = false
            },
        )
    }
}
