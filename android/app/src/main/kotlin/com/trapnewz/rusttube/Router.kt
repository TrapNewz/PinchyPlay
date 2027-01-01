// Which page is open. Every tab has pages of its own and keeps its place.

package com.trapnewz.rusttube

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

sealed interface Place {
    data class OfChannel(val channel: Channel) : Place
    data class OfPlaylist(val item: Item) : Place
    data class Mine(val page: String, val title: String) : Place
    data object Watching : Place
    data object Look : Place
    data object SponsorBlock : Place
    data object Shorts : Place
    data object Lists : Place
    data object Privacy : Place
    data object Profiles : Place
    data object About : Place
    data class Report(val isBug: Boolean) : Place
}

/** A page with its list, so that coming back finds everything where it was. */
class Page(val place: Place?) {
    val list = ListModel()
    val scroll = LazyGridState()
    /** For the pages of the settings, which are no lists. */
    val rows = ScrollState(0)

    // What Search shows
    var words by mutableStateOf("")
    var asked by mutableStateOf("")

    /** The order the subscriptions were loaded in. */
    var newestFirst = Settings.newestFirst

    /** Someone wants to see only this channel of their subscriptions. */
    var channel by mutableStateOf<Channel?>(null)
    val single = ListModel()
}

object Router {
    enum class Tab { HOME, SEARCH, SUBSCRIPTIONS, YOU }

    /** Out of the dock. You always stays, because the settings are in there. */
    private val hidden get() = Settings.hiddenTabs.split(",").toSet()
    val tabs get() = Tab.entries.filter(::has)

    fun has(tab: Tab) = tab == Tab.YOU || tab.name !in hidden

    fun set(tab: Tab, isThere: Boolean) {
        if (tab == Tab.YOU) return
        Settings.hiddenTabs = Tab.entries.filter { if (it == tab) !isThere else !has(it) }.joinToString(",") { it.name }
        isDockHidden = false
    }

    /** What the app opens with, and where "back" ends. */
    private val first get() = tabs.first()

    /** The first time it is asked for, the settings are open already. */
    private val chosen by lazy { mutableStateOf(first) }
    var tab: Tab
        get() = chosen.value
        private set(new) {
            chosen.value = new
        }
    private val pages = Tab.entries.associateWith { mutableStateListOf(Page(null)) }
    /** Out of the way while someone scrolls down. */
    var isDockHidden by mutableStateOf(false)

    /** Grows when someone wants new videos in the list that is open. */
    var refreshed by mutableIntStateOf(0)
        private set

    fun refresh() {
        refreshed++
    }

    fun goHome() {
        isDockHidden = false
        tab = first
    }

    fun page(tab: Tab): Page = pages.getValue(tab).last()

    fun open(new: Tab, scrollUp: (Page) -> Unit) {
        isDockHidden = false
        if (new != tab) {
            tab = new
            return
        }
        // A second tap leads back to the start, and there to the top.
        val all = pages.getValue(tab)
        if (all.size > 1) all.removeRange(1, all.size) else scrollUp(all[0])
    }

    fun show(place: Place) {
        isDockHidden = false
        Playing.isFull = false
        Playing.isOpen = false
        val all = pages.getValue(tab)
        if (all.last().place != place) all += Page(place)
    }

    val canGoBack get() = pages.getValue(tab).size > 1 || tab != first

    fun back() {
        isDockHidden = false
        val all = pages.getValue(tab)
        if (all.size > 1) all.removeAt(all.lastIndex) else tab = first
    }

    /** Another profile is open, and everything it shows is loaded anew. */
    fun leaveProfile(lands: Tab?) {
        for (all in pages.values) {
            all.clear()
            all += Page(null)
        }
        isDockHidden = false
        tab = lands ?: first
        round = Account.round
    }

    private var round = Account.round

    /** What is open can belong to the account that is gone. Without one there is nothing to forget. */
    fun forgetAccount() {
        if (round == Account.round) return
        round = Account.round
        for (all in pages.values) {
            all.removeAll { page ->
                val place = page.place
                place is Place.Mine || place is Place.OfPlaylist
            }
            all[0].channel = null
        }
        pages.getValue(Tab.SUBSCRIPTIONS)[0].list.clear()
    }
}
