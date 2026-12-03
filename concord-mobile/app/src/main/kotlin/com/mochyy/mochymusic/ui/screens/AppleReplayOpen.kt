// Concord: new — opening Apple's Replay from the card that names it.
package com.mochyy.mochymusic.ui.screens

import androidx.navigation.NavController
import com.mochyy.mochymusic.applesync.AppleReplaySource

/**
 * Replay now has a page of its own: the year picker, the year's numbers, its months and its top
 * lists. The card always lands there; the page reads Apple itself and draws the sign-in prompt when
 * the account is signed out. [source] stays in the signature for Home and a shelf, which still share
 * the same card-opening path.
 */
@Suppress("UNUSED_PARAMETER")
internal suspend fun openAppleReplay(navController: NavController, source: AppleReplaySource) {
    navController.navigate("apple_replay")
}
