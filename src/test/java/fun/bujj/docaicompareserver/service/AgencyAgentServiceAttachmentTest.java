package fun.bujj.docaicompareserver.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AgencyAgentServiceAttachmentTest {

    @Test
    void normalizesDocumentLayoutWhitespaceWithoutMarkingContentAsLong() {
        String normalized = AgencyAgentService.normalizeAttachmentText("\n\n\uFEFF   你好好画画我都完全到位你发i你   \n\n\n");
        AgencyAgentService.AttachmentTextClip clip = AgencyAgentService.clipAttachmentText(normalized, 20_000);

        assertEquals("你好好画画我都完全到位你发i你", normalized);
        assertEquals(normalized, clip.content());
        assertFalse(clip.truncated());
    }

    @Test
    void keepsParagraphBreaksButCollapsesExcessiveBlankLines() {
        String normalized = AgencyAgentService.normalizeAttachmentText("第一段\r\n\r\n\r\n\r\n第二段");

        assertEquals("第一段\n\n第二段", normalized);
    }

    @Test
    void marksSingleLargeAttachmentAsTruncated() {
        String text = "a".repeat(8_001);
        AgencyAgentService.AttachmentTextClip clip = AgencyAgentService.clipAttachmentText(text, 20_000);

        assertTrue(clip.truncated());
        assertTrue(clip.content().length() <= 8_000);
        assertTrue(clip.content().startsWith("a"));
        assertTrue(clip.content().contains("[附件内容过长，已截取部分文本]"));
    }

    @Test
    void marksAttachmentAsTruncatedWhenRemainingContextIsSmaller() {
        AgencyAgentService.AttachmentTextClip clip = AgencyAgentService.clipAttachmentText("abcdef", 3);

        assertTrue(clip.truncated());
        assertEquals("abc", clip.content());
    }
}
