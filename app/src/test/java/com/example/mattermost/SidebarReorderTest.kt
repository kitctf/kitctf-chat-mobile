package com.example.mattermost

import org.junit.Assert.assertEquals
import org.junit.Test

class SidebarReorderTest {
    private val pwn = Channel("pwn", "pwn", "O", lastPost = 30)
    private val crypto = Channel("crypto", "crypto", "O", lastPost = 10)
    private val web = Channel("web", "Web", "O", lastPost = 20)
    private val ada = Channel("ada", "Ada", "D", lastPost = 5)
    private val all = listOf(pwn, crypto, web, ada)

    private fun category(type: String, ids: List<String>, sorting: String = "") =
        Category(type, type, type, sorting, collapsed = false, channelIds = ids)

    private val favourites = category(FAVORITES, listOf("ada"))
    private val custom = category("custom", emptyList())
    private val channels = category(CHANNELS, listOf("pwn", "web", "crypto"))
    private val direct = category(DIRECT_MESSAGES, emptyList())
    private val categories = listOf(favourites, custom, channels, direct)

    private fun entries(direct: Boolean) = reorderEntries(sidebar(all, categories), direct)

    @Test
    fun eachTabListsItsOwnCategoriesAndTheEmptyOnesToo() {
        assertEquals(listOf("category:$FAVORITES", "category:custom", "category:$CHANNELS", "crypto", "pwn", "web"),
            entries(direct = false).map { it.key })
        assertEquals(listOf("category:$FAVORITES", "ada", "category:custom", "category:$DIRECT_MESSAGES"),
            entries(direct = true).map { it.key })
    }

    @Test
    fun anUnchangedArrangementChangesNothing() {
        val before = entries(direct = false)
        assertEquals(emptyList<Category>(), rearrangedCategories(categories, all, before, before, direct = false))
    }

    @Test
    fun reorderingInsideACategoryKeepsItsOrderAndSwitchesItToTheUsersOwn() {
        val before = entries(direct = false)
        val pwn = before.first { it.key == "pwn" }
        val after = before - pwn + pwn
        val changed = rearrangedCategories(categories, all, before, after, direct = false)
        assertEquals(listOf(listOf("crypto", "web", "pwn")), changed.map { it.channelIds })
        assertEquals(listOf("manual"), changed.map { it.sorting })
    }

    @Test
    fun movingToAnotherCategoryChangesBothAndKeepsTheOtherKindWhereItWas() {
        val before = entries(direct = false)
        // web goes under the (empty) custom category's heading.
        val web = before.first { it.key == "web" }
        val after = before.toMutableList().apply {
            remove(web)
            add(indexOfFirst { it.key == "category:custom" } + 1, web)
        }
        val changed = rearrangedCategories(categories, all, before, after, direct = false)
        assertEquals(listOf("custom", CHANNELS), changed.map { it.id })
        assertEquals(listOf(listOf("web"), listOf("crypto", "pwn")), changed.map { it.channelIds })
    }

    @Test
    fun aCategoryKeepsConversationsOfTheOtherTabInTheirPlace() {
        val before = entries(direct = false)
        val after = before.toMutableList().apply {
            val moved = first { it.key == "pwn" }
            remove(moved)
            add(indexOfFirst { it.key == "category:$FAVORITES" } + 1, moved)
        }
        val changed = rearrangedCategories(categories, all, before, after, direct = false)
        assertEquals(listOf(listOf("pwn", "ada")), changed.filter { it.id == FAVORITES }.map { it.channelIds })
    }

    @Test
    fun favouritesAreTheConversationsInTheFavouritesCategory() {
        assertEquals(setOf("ada"), favoured(categories))
    }

    @Test
    fun theDirectMessagesCategoryIgnoresOrderButTakesAndLosesMembers() {
        val grace = Channel("grace", "Grace", "D", lastPost = 1)
        val everyone = all + grace
        val withDms = listOf(category(FAVORITES, emptyList()), custom, channels, category(DIRECT_MESSAGES, listOf("grace", "ada")))
        val before = reorderEntries(sidebar(everyone, withDms), direct = true)
        val graceRow = before.first { it.key == "grace" }
        // A different order inside the category is no change.
        val inside = before.filter { it.key != "ada" && it.key != "grace" }.let { rest ->
            rest + before.first { it.key == "grace" } + before.first { it.key == "ada" }
        }
        assertEquals(emptyList<Category>(), rearrangedCategories(withDms, everyone, before, inside, direct = true))
        // Moving one out into the custom category changes both, and the direct messages category keeps its sorting.
        val after = before.toMutableList().apply {
            remove(graceRow)
            add(indexOfFirst { it.key == "category:custom" } + 1, graceRow)
        }
        val changed = rearrangedCategories(withDms, everyone, before, after, direct = true)
        assertEquals(listOf("custom", DIRECT_MESSAGES), changed.map { it.id })
        assertEquals(listOf("manual", ""), changed.map { it.sorting })
    }
}
