package com.browntowndev.enclave.detekt

import io.gitlab.arturbosch.detekt.api.Config
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class RequireStableKeysInLazyListsTest {
    private val rule = RequireStableKeysInLazyLists(Config.empty)

    @Test
    fun flagsItemsWithoutKeyInLazyColumn() {
        assertEquals(
            1,
            countFindings(
                rule,
                "feature/chat/src/main/kotlin/MessageList.kt",
                """
                fun messages(messages: List<Message>) {
                    LazyColumn {
                        items(messages) { message -> MessageRow(message) }
                    }
                }
                """.trimIndent(),
            ),
        )
    }

    @Test
    fun flagsItemsIndexedWithoutKey() {
        assertEquals(
            1,
            countFindings(
                rule,
                "feature/history/src/main/kotlin/HistoryScreen.kt",
                """
                fun history(chats: List<Chat>) {
                    LazyColumn {
                        itemsIndexed(chats) { _, chat -> HistoryRow(chat) }
                    }
                }
                """.trimIndent(),
            ),
        )
    }

    @Test
    fun flagsItemsWithoutKeyInEachLazyContainer() {
        assertEquals(
            5,
            countFindings(
                rule,
                "core/presentation/ui/src/main/kotlin/com/browntowndev/enclave/core/ui/component/sheet/Sheet.kt",
                """
                fun grids(albums: List<Album>) {
                    LazyRow { items(albums) { album -> AlbumChip(album) } }
                    LazyVerticalGrid { items(albums) { album -> AlbumCard(album) } }
                    LazyHorizontalGrid { items(albums) { album -> AlbumCard(album) } }
                    LazyVerticalStaggeredGrid { items(albums) { album -> AlbumCard(album) } }
                    LazyHorizontalStaggeredGrid { items(albums) { album -> AlbumCard(album) } }
                }
                """.trimIndent(),
            ),
        )
    }

    @Test
    fun allowsItemsWithExplicitKey() {
        assertEquals(
            0,
            countFindings(
                rule,
                "feature/studio/src/main/kotlin/GalleryScreen.kt",
                """
                fun gallery(albums: List<Album>) {
                    LazyColumn {
                        items(items = albums, key = { album -> album.id }) { album -> AlbumCard(album) }
                    }
                    LazyVerticalGrid {
                        items(count = albums.size, key = { index -> albums[index].id }) { index ->
                            AlbumCard(albums[index])
                        }
                    }
                }
                """.trimIndent(),
            ),
        )
    }

    @Test
    fun allowsPositionalKeyLambda() {
        assertEquals(
            0,
            countFindings(
                rule,
                "feature/chat/src/main/kotlin/MessageList.kt",
                """
                fun messages(messages: List<Message>) {
                    LazyColumn {
                        items(messages, { message -> message.id }) { message -> MessageRow(message) }
                        itemsIndexed(messages, { _, message -> message.id }) { _, message -> MessageRow(message) }
                    }
                }
                """.trimIndent(),
            ),
        )
    }

    @Test
    fun flagsItemsInLazyListScopeExtension() {
        assertEquals(
            1,
            countFindings(
                rule,
                "feature/settings/src/main/kotlin/LocalModelsBottomSheet.kt",
                """
                fun LazyListScope.modelPacksSection(modelPacks: List<Pack>) {
                    items(modelPacks) { pack -> PackCard(pack) }
                }
                """.trimIndent(),
            ),
        )
    }

    @Test
    fun flagsItemsInLazyListScopeLambda() {
        assertEquals(
            1,
            countFindings(
                rule,
                "feature/settings/src/main/kotlin/LocalModelsBottomSheet.kt",
                """
                fun section(content: LazyListScope.() -> Unit = {
                    items(modelPacks) { pack -> PackCard(pack) }
                }) = Unit
                """.trimIndent(),
            ),
        )
    }

    @Test
    fun flagsAliasedLazyListScopeExtension() {
        assertEquals(
            1,
            countFindings(
                rule,
                "feature/settings/src/main/kotlin/LocalModelsBottomSheet.kt",
                """
                import androidx.compose.foundation.lazy.LazyListScope as RowScope

                fun RowScope.modelPacksSection(modelPacks: List<Pack>) {
                    items(modelPacks) { pack -> PackCard(pack) }
                }
                """.trimIndent(),
            ),
        )
    }

    @Test
    fun flagsNullKey() {
        assertEquals(
            3,
            countFindings(
                rule,
                "app/src/main/kotlin/Home.kt",
                """
                fun home(rows: List<Row>) {
                    LazyColumn {
                        items(rows, key = null) { row -> RowCard(row) }
                        items(rows, key = (null)) { row -> RowCard(row) }
                        items(rows, key = null as ((Row) -> Any)?) { row -> RowCard(row) }
                    }
                }
                """.trimIndent(),
            ),
        )
    }

    @Test
    fun flagsAliasedItemsInsideAliasedContainer() {
        assertEquals(
            1,
            countFindings(
                rule,
                "feature/chat/src/main/kotlin/MessageList.kt",
                """
                import androidx.compose.foundation.lazy.LazyColumn as ColumnList
                import androidx.compose.foundation.lazy.items as rows

                fun messages(messages: List<Message>) {
                    ColumnList {
                        rows(messages) { message -> MessageRow(message) }
                    }
                }
                """.trimIndent(),
            ),
        )
    }

    @Test
    fun allowsItemsOutsideLazyContainer() {
        assertEquals(
            0,
            countFindings(
                rule,
                "feature/chat/src/main/kotlin/MessageList.kt",
                """
                fun notAList(messages: List<Message>) {
                    items(messages) { message -> MessageRow(message) }
                }
                """.trimIndent(),
            ),
        )
    }

    @Test
    fun allowsSingleItemSlot() {
        assertEquals(
            0,
            countFindings(
                rule,
                "feature/history/src/main/kotlin/HistoryScreen.kt",
                """
                fun history() {
                    LazyColumn {
                        item { Header() }
                    }
                }
                """.trimIndent(),
            ),
        )
    }

    @Test
    fun ignoresTestSources() {
        assertEquals(
            0,
            countFindings(
                rule,
                "feature/chat/src/test/kotlin/MessageListTest.kt",
                """
                fun messages(messages: List<Message>) {
                    LazyColumn {
                        items(messages) { message -> MessageRow(message) }
                    }
                }
                """.trimIndent(),
            ),
        )
    }

    @Test
    fun ignoresInfrastructure() {
        assertEquals(
            0,
            countFindings(
                rule,
                "core/infrastructure/data/src/main/kotlin/Worker.kt",
                """
                fun work(messages: List<Message>) {
                    LazyColumn {
                        items(messages) { message -> MessageRow(message) }
                    }
                }
                """.trimIndent(),
            ),
        )
    }
}
