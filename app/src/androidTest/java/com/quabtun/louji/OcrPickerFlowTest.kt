package com.quabtun.louji

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.quabtun.louji.data.SharePayload
import java.io.File
import java.util.UUID
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * OCR 原文拾取已彻底下线：订单截图只做自动字段填入，编辑页不再出现 `ocr_line_picker`。
 */
@RunWith(AndroidJUnit4::class)
class OcrPickerFlowTest {
    @get:Rule(order = 0)
    val updateRule = DisableUpdateRule()

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun reset() {
        clearData()
        compose.waitForIdle()
    }

    @After
    fun tearDown() {
        clearData()
    }

    @Test
    fun orderScreenshotAutoFillsFieldsWithoutRawLinePicker(): Unit = runBlocking {
        val app = ApplicationProvider.getApplicationContext<LouJiApp>()
        val image = File(app.cacheDir, "ocr-order-${UUID.randomUUID()}.png").apply {
            writeBytes(textPng("某巷3栋302房尾号4821"))
        }
        val uri = Uri.fromFile(image)

        val ocr = withTimeout(180_000) { app.container.orderTextRecognizer.analyze(uri) }
        assertTrue(
            "OCR should read the drawn text (reason=${ocr.errorReason})",
            ocr.visualLines.isNotEmpty(),
        )
        val media = app.container.mediaStore.importFromUri(uri)

        app.container.shareIntake.submit(SharePayload(ocr = ocr, imageMedia = media))

        compose.onNodeWithTag("create_record").performClick()
        compose.waitUntil(15_000) {
            compose.onAllNodesWithTag("field_room").fetchSemanticsNodes().isNotEmpty()
        }
        // 字段自动填入，且不再有 OCR 原文候选面板。
        compose.onNodeWithTag("field_room").assertTextContains("302")
        compose.onNodeWithTag("ocr_line_picker").assertDoesNotExist()
    }

    private fun textPng(text: String): ByteArray {
        val bitmap = Bitmap.createBitmap(960, 280, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)
        val paint = Paint().apply {
            color = Color.BLACK
            textSize = 68f
            isAntiAlias = true
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }
        canvas.drawText(text, 40f, 170f, paint)
        val output = java.io.ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)
        bitmap.recycle()
        return output.toByteArray()
    }

    private fun clearData() {
        val app = ApplicationProvider.getApplicationContext<LouJiApp>()
        runBlocking {
            app.container.shareIntake.consume()
            app.container.repository.clearAll()
            app.container.mediaStore.sweepOrphans(emptySet())
        }
        app.container.deleteUndo.consume()
    }
}
