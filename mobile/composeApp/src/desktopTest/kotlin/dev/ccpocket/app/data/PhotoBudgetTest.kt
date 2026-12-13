package dev.ccpocket.app.data

import dev.ccpocket.protocol.WIRE_MAX_FRAME_BYTES
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The advertised four-photo limit must fit one encrypted prompt on both composer surfaces. */
class PhotoBudgetTest {
    @Test
    fun the_attach_limit_of_photos_at_the_compression_target_all_fit_one_frame() {
        val scope = CoroutineScope(Dispatchers.Unconfined)
        try {
            val repo = PocketRepository(scope)
            repeat(PocketRepository.MAX_IMAGES) { i ->
                repo.pendingImages.add(PendingImage(i.toLong(), ByteArray(PocketRepository.IMG_MAX_BYTES), ImgState.Ready))
            }
            repo.newTaskImages.addAll(repo.pendingImages)
            repo.removePendingImage(-1) // no-op removal: re-runs the budget pass
            repo.removeNewTaskImage(-1)
            assertEquals(List(PocketRepository.MAX_IMAGES) { ImgState.Ready }, repo.pendingImages.map { it.state })
            assertTrue(repo.canStartTask(""))
        } finally { scope.cancel() }
    }

    @Test
    fun the_budget_stays_well_inside_the_wire_frame_cap() {
        // prompt text + JSON envelope + E2E framing ride the same frame
        assertTrue(PocketRepository.IMAGE_BUDGET_B64 * 2 < WIRE_MAX_FRAME_BYTES)
    }
}
