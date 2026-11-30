package eu.reluxgroup.landian

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import eu.reluxgroup.landian.core.badge.LandianBadgeComposer
import eu.reluxgroup.landian.core.data.RustStoreRepository
import eu.reluxgroup.landian.core.data.db.TransferDirection
import eu.reluxgroup.landian.core.data.db.TransferRecord
import eu.reluxgroup.landian.core.data.db.TransferStatus
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TransferInstrumentedTest {

    private lateinit var storeRepo: RustStoreRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        storeRepo = RustStoreRepository.getInstance(context)
        storeRepo.clearTransfers()
    }

    @After
    fun tearDown() {
        storeRepo.clearTransfers()
    }

    @Test
    fun rustSqliteTransferStorePersistsUpdatesAndSearchesRecords() = runBlocking {
        val id = storeRepo.insert(
            TransferRecord(
                fileName = "invoice_2026.pdf",
                sourcePath = "/storage/emulated/0/Download/invoice_2026.pdf",
                targetPath = "/storage/emulated/10/Download/Landian/invoice_2026.pdf",
                mimeType = "application/pdf",
                sizeBytes = 42_000L,
                direction = TransferDirection.PERSONAL_TO_WORK.name,
                isMove = false,
                status = TransferStatus.IN_PROGRESS.name,
            ),
        )
        storeRepo.updateStatus(
            id = id,
            status = TransferStatus.COMPLETED.name,
            targetPath = "/storage/emulated/10/Download/Landian/invoice_2026.pdf",
            blake3Hex = "deadbeef",
            transferredBytes = 42_000L,
        )

        val all = storeRepo.observeAll().first()
        assertEquals(1, all.size)
        assertEquals(TransferStatus.COMPLETED.name, all.first().status)
        assertEquals("deadbeef", all.first().blake3Hex)

        val searched = storeRepo.searchByFileName("invoice")
        assertEquals(1, searched.size)
        assertNotNull(storeRepo.getLatest())
    }

    @Test
    fun landianBadgeComposerOverlaysBlueDropOntoAppIconBitmap() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val base = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.WHITE)
        }
        val composed = LandianBadgeComposer.composeBadgedIcon(context, base, outputSizePx = 192)
        assertEquals(192, composed.width)
        assertEquals(192, composed.height)
    }
}
