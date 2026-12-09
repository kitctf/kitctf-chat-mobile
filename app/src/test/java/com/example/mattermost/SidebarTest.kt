package com.example.mattermost

import org.junit.Assert.assertEquals
import org.junit.Test

class SidebarTest {
    private val pwn = Channel("pwn", "pwn", "O", lastPost = 30)
    private val crypto = Channel("crypto", "crypto", "O", lastPost = 10)
    private val web = Channel("web", "Web", "O", lastPost = 20)
    private val ada = Channel("ada", "Ada", "D", lastPost = 5)
    private val bob = Channel("bob", "Bob", "D", lastPost = 50)

    private fun category(type: String, ids: List<String>, sorting: String = "") =
        Category(type, type, type, sorting, collapsed = false, channelIds = ids)

    @Test
    fun keepsTheServersOrderAndSortsEachCategoryLikeTheWebApp() {
        val sections = sidebar(
            listOf(pwn, crypto, web, ada, bob),
            listOf(
                category(FAVORITES, listOf("web")),
                category("custom", listOf("pwn", "crypto"), sorting = "manual"),
                category(CHANNELS, emptyList()),
                category(DIRECT_MESSAGES, listOf("ada", "bob"), sorting = "recent"),
            ),
        )
        assertEquals(listOf(FAVORITES, "custom", CHANNELS, DIRECT_MESSAGES), sections.map { it.category?.type })
        assertEquals(listOf(listOf(web), listOf(pwn, crypto), emptyList(), listOf(bob, ada)), sections.map { it.channels })
    }

    @Test
    fun listsAFavouriteOnlyInFavouritesAndAnyOtherConversationOnlyOnce() {
        // The server keeps a favourite in its own category as well, and may list a conversation in two categories.
        val sections = sidebar(listOf(pwn, crypto, web), listOf(
            category("custom", listOf("pwn", "crypto")),
            category(FAVORITES, listOf("pwn")),
            category("other", listOf("crypto", "web")),
            category(CHANNELS, listOf("web")),
        ))
        assertEquals(listOf(listOf(crypto), listOf(pwn), listOf(web), emptyList()), sections.map { it.channels })
    }

    @Test
    fun sortsByNameByDefaultAndByLatestMessageForDirectMessages() {
        val sections = sidebar(listOf(pwn, crypto, web, ada, bob), listOf(
            category(CHANNELS, listOf("pwn", "web", "crypto")),
            category(DIRECT_MESSAGES, listOf("ada", "bob")),
        ))
        assertEquals(listOf(listOf(crypto, pwn, web), listOf(bob, ada)), sections.map { it.channels })
    }

    @Test
    fun putsConversationsInNoCategoryInTheDefaultOneForTheirKind() {
        val sections = sidebar(listOf(pwn, crypto, ada), listOf(
            category(CHANNELS, listOf("pwn")),
            category(DIRECT_MESSAGES, emptyList()),
        ))
        assertEquals(listOf(listOf(crypto, pwn), listOf(ada)), sections.map { it.channels })
    }

    @Test
    fun withoutCategoriesListsEverythingTogether() {
        assertEquals(listOf(SidebarSection(null, listOf(bob, pwn, web, crypto, ada))),
            sidebar(listOf(pwn, crypto, web, ada, bob), emptyList()))
    }

    @Test
    fun listsAReversedCategoryBackToFrontUnlessItIsInTheUsersOrder() {
        val categories = listOf(
            category("names", listOf("pwn", "web")),
            category("latest", listOf("ada", "bob"), sorting = "recent"),
            category("mine", listOf("misc", "crypto"), sorting = "manual"),
        )
        val misc = Channel("misc", "misc", "O", lastPost = 1)
        val sections = sidebar(listOf(pwn, crypto, web, ada, bob, misc), categories, reversed = setOf("names", "latest", "mine"))
        assertEquals(listOf(listOf(web, pwn), listOf(ada, bob), listOf(misc, crypto)), sections.map { it.channels })
    }

    @Test
    fun reversesAlphabeticalAndRecentSortsIndependently() {
        val sections = sidebar(listOf(pwn, crypto, web, ada, bob), listOf(
            category("names", listOf("pwn", "web", "crypto")),
            category("latest", listOf("ada", "bob"), sorting = "recent"),
        ), reversed = setOf("names", "latest"))
        assertEquals(listOf(listOf(web, pwn, crypto), listOf(ada, bob)), sections.map { it.channels })
    }
}
