// Which page is open. Every tab has pages of its own and keeps its place.

package com.trapnewz.rusttube

import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

sealed interface Place {
    data class OfChannel(val channel: Channel) : Place
    data class OfPlaylist(val item: Item) : Place
    data class Mine(val page: String, val title: String) : Place
    data object Watching : Place
    data object Look : Place
    data object Privacy : Place
    data object About : Place
}

/** A page with its list, so that coming back finds everything where it was. */
class Page(val place: Place?) {
    val list = ListModel()
    val scroll = LazyGridState()

    // What Search shows
    var words by mutableStateOf("")
    var asked by mutableStateOf("")

    /** Someone wants to see only this channel of their subscriptions. */
    var channel by mutableStateOf<Channel?>(null)
    val single = ListModel()
}

object Router {
    enum class Tab { HOME, SEARCH, SUBSCRIPTIONS, YOU }

    var tab by mutableStateOf(Tab.HOME)
        private set
    private val pages = Tab.entries.associateWith { mutableStateListOf(Page(null)) }
    /** Out of the way while someone scrolls down. */
    var isDockHidden by mutableStateOf(false)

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

    val canGoBack get() = pages.getValue(tab).size > 1 || tab != Tab.HOME

    fun back() {
        isDockHidden = false
        val all = pages.getValue(tab)
        if (all.size > 1) all.removeAt(all.lastIndex) else tab = Tab.HOME
    }

    private var round = 0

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
