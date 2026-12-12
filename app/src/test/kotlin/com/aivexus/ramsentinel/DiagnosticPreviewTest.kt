package com.aivexus.ramsentinel

import org.junit.Assert.*
import org.junit.Test

class DiagnosticPreviewTest {
    @Test fun onlyNumericSamplesAndClosedReasonsAreEncoded() {
        val marker = "com.openai.chatgpt /secret api-key"
        val json = DiagnosticPreview.encode(1, listOf(
            "1200\tCRITICAL\t700\t600",
            "1100\t$marker\t700\t600",
            "1100\tNORMAL\t-1\t600",
            "1100\tNORMAL\t20\t600\t$marker",
        ), listOf(
            DiagnosticPreview.Exit(1000, "LOW_MEMORY"),
            DiagnosticPreview.Exit(1002, marker),
            DiagnosticPreview.Exit(-1, "ANR"),
        ))
        assertEquals(
            "{\"schema\":\"aivexus.sentinel.preview.v1\",\"version_code\":1," +
                "\"ram_samples\":[{\"epoch_ms\":1200,\"level\":\"CRITICAL\",\"free_mb\":700,\"threshold_mb\":600}]," +
                "\"sentinel_exits\":[{\"epoch_ms\":1000,\"reason\":\"LOW_MEMORY\"}]}",
            json,
        )
        assertFalse(json.contains(marker))
    }

    @Test fun keepsOnlyTheNewest120Samples() {
        val captures = (1..150).map { "$it\tNORMAL\t2200\t500" }
        val json = DiagnosticPreview.encode(1, captures, emptyList())
        assertEquals(120, Regex("\"free_mb\"").findAll(json).count())
        assertFalse(json.contains("\"epoch_ms\":30,"))
        assertTrue(json.contains("\"epoch_ms\":31,"))
    }
}
