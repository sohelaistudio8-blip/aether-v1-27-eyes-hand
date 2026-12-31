package com.yasin.assistant.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.16: YouTube step verification helpers. */
class YouTubeCheckTest {

    @Test
    fun pauseControlMeansPlaying() {
        assertTrue(YouTubeCheck.isPauseControl("Pause"))
        assertTrue(YouTubeCheck.isPauseControl("Pause video"))
        assertFalse(YouTubeCheck.isPauseControl("Play video"))
    }

    @Test
    fun playControlMeansStopped() {
        assertTrue(YouTubeCheck.isPlayControl("Play"))
        assertTrue(YouTubeCheck.isPlayControl("Play video"))
        assertFalse(YouTubeCheck.isPlayControl("Pause"))
    }

    @Test
    fun likeButtonAndLikedState() {
        assertTrue(YouTubeCheck.isLikeButton("Like"))
        assertTrue(YouTubeCheck.isLikeButton("Like this video"))
        assertFalse(YouTubeCheck.isLikeButton("Liked"))
        assertFalse(YouTubeCheck.isLikeButton("Dislike"))
        assertFalse(YouTubeCheck.isLikeButton("1.2K likes"))
        assertTrue(YouTubeCheck.isLiked("Liked"))
        assertTrue(YouTubeCheck.isLiked("Remove like"))
        assertTrue(YouTubeCheck.isLiked("Unlike"))
        assertFalse(YouTubeCheck.isLiked("Like"))
    }

    @Test
    fun subscribeButtonAndSubscribedState() {
        assertTrue(YouTubeCheck.isSubscribeButton("Subscribe"))
        assertTrue(YouTubeCheck.isSubscribeButton("সাবস্ক্রাইব"))
        assertFalse(YouTubeCheck.isSubscribeButton("Subscribed"))
        assertFalse(YouTubeCheck.isSubscribeButton("Subscriptions"))
        assertTrue(YouTubeCheck.isSubscribed("Subscribed"))
        assertTrue(YouTubeCheck.isSubscribed("Unsubscribe"))
        assertTrue(YouTubeCheck.isSubscribed("সাবস্ক্রাইব করা হয়েছে"))
    }

    @Test
    fun miniPlayerIsRecognised() {
        assertTrue(YouTubeCheck.isMiniPlayer("Mini player"))
        assertTrue(YouTubeCheck.isMiniPlayer("Close miniplayer"))
        assertFalse(YouTubeCheck.isMiniPlayer("Surah Rahman"))
    }

    @Test
    fun playingNeedsPauseOrProgress() {
        assertTrue(YouTubeCheck.playing(pauseControlVisible = true))
        assertTrue(YouTubeCheck.playing(false, 0.10f, 0.14f))
        assertFalse(YouTubeCheck.playing(false, 0.10f, 0.10f))
    }

    @Test
    fun bestTitlePicksTheClosestVideo() {
        val titles = listOf("Ad: Shopping offer", "Surah Ar-Rahman Beautiful Recitation", "Funny cats")
        val idx = YouTubeCheck.bestTitleIndex("surah rahman", titles)
        assertEquals(1, idx)
        assertEquals(-1, YouTubeCheck.bestTitleIndex("surah rahman", listOf("Funny cats", "News today")))
        assertEquals(-1, YouTubeCheck.bestTitleIndex("", titles))
    }
}
