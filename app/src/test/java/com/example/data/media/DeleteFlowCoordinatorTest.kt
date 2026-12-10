package com.example.data.media

import android.app.Activity
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.os.Build
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.AudioTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DeleteFlowCoordinatorTest {

    private fun sampleTrack(id: Long, uri: String = "content://media/external/audio/media/$id") =
        AudioTrack(
            id = id,
            contentUri = uri,
            title = "Song $id",
            artist = "Artist $id",
            album = "Album $id",
            folderName = "Music",
            mimeType = "audio/mpeg",
            durationMs = 180_000L,
            sizeBytes = 4_000_000L,
            albumArtUri = null,
            dateAddedSec = 1_700_000_000L
        )

    private fun fakeIntentSender(requestCode: Int = 1): IntentSender {
        val context = ApplicationProvider.getApplicationContext<Context>()
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            Intent("com.example.TEST_DELETE_$requestCode"),
            PendingIntent.FLAG_IMMUTABLE
        ).intentSender
    }

    private class FakeDeleteGateway(
        override val sdkInt: Int,
        var legacyWriteGranted: Boolean = true,
        var trashSenderFactory: (List<String>, Boolean) -> IntentSender? = { _, _ -> null },
        var deleteSenderFactory: (List<String>) -> IntentSender? = { _ -> null },
        var directDeleteHandler: (String) -> DirectDeleteOutcome = { DirectDeleteOutcome.Deleted }
    ) : DeviceDeleteGateway {
        val trashCalls = mutableListOf<Pair<List<String>, Boolean>>()
        val permanentDeleteCalls = mutableListOf<List<String>>()
        val directDeleteCalls = mutableListOf<String>()

        override fun hasLegacyWritePermission(): Boolean = legacyWriteGranted

        override fun createTrashIntentSender(uris: List<String>, isTrashed: Boolean): IntentSender? {
            trashCalls.add(uris to isTrashed)
            return trashSenderFactory(uris, isTrashed)
        }

        override fun createDeleteIntentSender(uris: List<String>): IntentSender? {
            permanentDeleteCalls.add(uris)
            return deleteSenderFactory(uris)
        }

        override fun deleteUriDirect(uri: String): DirectDeleteOutcome {
            directDeleteCalls.add(uri)
            return directDeleteHandler(uri)
        }
    }

    @Test
    fun `API 30 plus batches all MediaStore tracks into one trash request and updates only on RESULT_OK`() {
        val sender = fakeIntentSender(10)
        val gateway = FakeDeleteGateway(
            sdkInt = Build.VERSION_CODES.R,
            trashSenderFactory = { _, _ -> sender }
        )
        val coordinator = DeleteFlowCoordinator(gateway)
        val tracks = listOf(sampleTrack(1), sampleTrack(2), sampleTrack(3))

        val result = coordinator.beginDeviceDelete(tracks)
        assertTrue(result is DeleteRequestResult.LaunchIntentSender)
        val launch = result as DeleteRequestResult.LaunchIntentSender
        assertEquals(DeletePromptMode.API30_TRASH, launch.mode)
        assertEquals(1, gateway.trashCalls.size)
        assertEquals(tracks.map { it.contentUri }, gateway.trashCalls.first().first)
        assertTrue(gateway.trashCalls.first().second)

        // User cancels -> Cancelled, nothing deleted
        val cancelled = coordinator.onIntentSenderResult(
            resultCode = Activity.RESULT_CANCELED,
            tracks = launch.tracks,
            mode = launch.mode
        )
        assertTrue(cancelled is DeleteRequestResult.Cancelled)

        // User confirms -> Completed with Undo trash available
        val confirmed = coordinator.onIntentSenderResult(
            resultCode = Activity.RESULT_OK,
            tracks = launch.tracks,
            mode = launch.mode
        )
        assertTrue(confirmed is DeleteRequestResult.Completed)
        val completed = confirmed as DeleteRequestResult.Completed
        assertEquals(tracks, completed.deletedTracks)
        assertTrue(completed.canUndoTrash)

        // Undo untrash passes isTrashed = false
        val undoSender = coordinator.beginUntrashUndo(tracks.map { it.contentUri })
        assertNotNull(undoSender)
        assertEquals(2, gateway.trashCalls.size)
        assertFalse(gateway.trashCalls.last().second)
    }

    @Test
    fun `API 29 RecoverableSecurityException launches IntentSender and retries once on RESULT_OK`() {
        val sender = fakeIntentSender(29)
        var attempts = 0
        val gateway = FakeDeleteGateway(
            sdkInt = Build.VERSION_CODES.Q,
            directDeleteHandler = {
                attempts++
                if (attempts == 1) DirectDeleteOutcome.RecoverableSecurity(sender)
                else DirectDeleteOutcome.Deleted
            }
        )
        val coordinator = DeleteFlowCoordinator(gateway)
        val track = sampleTrack(29)

        val first = coordinator.beginDeviceDelete(listOf(track))
        assertTrue(first is DeleteRequestResult.LaunchIntentSender)
        val launch = first as DeleteRequestResult.LaunchIntentSender
        assertEquals(DeletePromptMode.API29_RECOVERABLE_RETRY, launch.mode)

        val afterOk = coordinator.onIntentSenderResult(
            resultCode = Activity.RESULT_OK,
            tracks = launch.tracks,
            mode = launch.mode
        )
        assertTrue(afterOk is DeleteRequestResult.Completed)
        assertEquals(listOf(track), (afterOk as DeleteRequestResult.Completed).deletedTracks)
        assertEquals(2, attempts)
    }

    @Test
    fun `API 28 without write permission requests legacy permission and with permission deletes directly`() {
        val track = sampleTrack(28)
        val deniedGateway = FakeDeleteGateway(
            sdkInt = Build.VERSION_CODES.P,
            legacyWriteGranted = false
        )
        val deniedResult = DeleteFlowCoordinator(deniedGateway).beginDeviceDelete(listOf(track))
        assertTrue(deniedResult is DeleteRequestResult.RequestLegacyWritePermission)
        assertTrue(deniedGateway.directDeleteCalls.isEmpty())

        val grantedGateway = FakeDeleteGateway(
            sdkInt = Build.VERSION_CODES.P,
            legacyWriteGranted = true
        )
        val grantedResult = DeleteFlowCoordinator(grantedGateway).beginDeviceDelete(listOf(track))
        assertTrue(grantedResult is DeleteRequestResult.Completed)
        assertEquals(listOf(track.contentUri), grantedGateway.directDeleteCalls)
    }

    @Test
    fun `API 30 plus beginPermanentDelete dispatches createDeleteRequest and formatDeletesInDays formats days`() {
        val permSender = fakeIntentSender(99)
        val gateway = FakeDeleteGateway(
            sdkInt = Build.VERSION_CODES.R,
            deleteSenderFactory = { permSender }
        )
        val coordinator = DeleteFlowCoordinator(gateway)
        val uris = listOf(
            "content://media/external/audio/media/10",
            "content://media/external/audio/media/11"
        )
        val sender = coordinator.beginPermanentDelete(uris)
        assertEquals(permSender, sender)
        assertEquals(listOf(uris), gateway.permanentDeleteCalls)

        val now = 1_700_000_000L
        assertEquals(
            "Deletes in 12 days",
            AndroidDeviceDeleteGateway.formatDeletesInDays(dateExpiresSec = now + 12L * 86_400L, nowSec = now)
        )
        assertEquals(
            "Deletes in 0 days",
            AndroidDeviceDeleteGateway.formatDeletesInDays(dateExpiresSec = now - 60L, nowSec = now)
        )
    }
}
