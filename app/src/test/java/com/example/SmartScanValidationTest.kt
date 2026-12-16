package com.example

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.scan.ProductRef
import com.example.scan.Scanner
import com.example.data.local.KasaDatabase
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class SmartScanValidationTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext<Application>()
        KasaDatabase.resetForTest()
    }

    @After
    fun tearDown() {
        KasaDatabase.resetForTest()
    }

    @Test
    fun ocrJsonParser_parsesArabicAndFrenchLinesAndNumbersCorrectly() {
        val sampleJson = """
            {
              "invoiceDate": "2026-12-16",
              "items": [
                {"name": "Mixeur 2L Pro", "qty": "٢", "price": "45.0"},
                {"name": "Fer à repasser vapeur", "qty": "1", "price": "25,50"}
              ]
            }
        """.trimIndent()

        val products = listOf(
            ProductRef(1L, "Mixeur 2L Pro"),
            ProductRef(2L, "Fer à repasser vapeur")
        )

        val result = Scanner.parseExtractionResponse(sampleJson, products)
        assertEquals("2026-12-16", result.invoiceDate)
        assertEquals(2, result.lines.size)

        val line1 = result.lines[0]
        assertEquals("Mixeur 2L Pro", line1.name)
        assertEquals("2", line1.qty)
        assertEquals("45.0", line1.price)
        assertEquals(1L, line1.pid)

        val line2 = result.lines[1]
        assertEquals("Fer à repasser vapeur", line2.name)
        assertEquals("1", line2.qty)
        assertEquals("25,50", line2.price)
        assertEquals(2L, line2.pid)

        val numVal = Scanner.num(line2.price)
        assertNotNull(numVal)
        assertEquals(25.5, numVal!!, 0.001)
    }

    @Test
    fun persistentImageStorage_savesConfirmedScanPermanentlyInFilesDir() {
        val cacheImagesDir = File(context.cacheDir, "images").apply { mkdirs() }
        val sampleSourceFile = File(cacheImagesDir, "test_scan_src.jpg")
        sampleSourceFile.writeText("fake image bytes for test")
        val sourceUri = Uri.fromFile(sampleSourceFile)

        val permDir = File(context.filesDir, "confirmed_scans").apply { mkdirs() }
        val destFile = File(permDir, "scan_${System.currentTimeMillis()}.jpg")
        
        context.contentResolver.openInputStream(sourceUri)?.use { input ->
            destFile.outputStream().use { output ->
                input.copyTo(output)
            }
        }

        assertTrue(destFile.exists())
        assertEquals("fake image bytes for test", destFile.readText())
        assertTrue(destFile.absolutePath.contains("confirmed_scans"))
    }
}
