package com.echelon.eve.fly.jobs

import com.echelon.eve.core.model.IndustryJob
import com.echelon.eve.ui.components.TypeArt
import org.junit.Assert.assertEquals
import org.junit.Test

/** A job card's picture comes from ESI's activity_id: research runs on an original, copying and invention make copies. */
class JobPictureTest {
    private val blueprint = 1137L
    private val item = 209L
    private fun job(activity: Int, product: Long?) = IndustryJob(1, activity, blueprint, product, runs = 9, startDate = "2026-12-01T00:00:00Z", endDate = "2026-12-02T00:00:00Z")

    @Test fun `TE and ME research show the blueprint original`() {
        assertEquals(blueprint to TypeArt.Original, jobPicture(job(3, blueprint)))
        assertEquals(blueprint to TypeArt.Original, jobPicture(job(4, blueprint)))
    }

    @Test fun `copying, invention and reverse engineering show the copy they make`() {
        assertEquals(blueprint to TypeArt.Copy, jobPicture(job(5, blueprint)))
        assertEquals(2410L to TypeArt.Copy, jobPicture(job(8, 2410)))
        assertEquals(2410L to TypeArt.Copy, jobPicture(job(7, 2410)))
    }

    @Test fun `manufacturing and reactions show the item's icon`() {
        assertEquals(item to TypeArt.Icon, jobPicture(job(1, item)))
        assertEquals(item to TypeArt.Icon, jobPicture(job(9, item)))
        assertEquals(item to TypeArt.Icon, jobPicture(job(11, item)))
    }

    @Test fun `without a product the blueprint run is shown`() {
        assertEquals(blueprint to TypeArt.Original, jobPicture(job(1, null)))
        assertEquals(blueprint to TypeArt.Copy, jobPicture(job(8, null)))
        assertEquals(blueprint to TypeArt.Relic, jobPicture(job(7, null)))
    }
}
