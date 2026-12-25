package dev.npcmemory.plugin;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BrainClientTest {

    @Test
    void parsesChatSuccessAndWhitelistsAction() {
        BrainClient.ChatResult ok = BrainClient.parseChatBody(200,
                "{\"reply\":\"Hmph.\",\"action\":{\"type\":\"look_at\",\"args\":{}},\"remaining\":42}");
        assertEquals(200, ok.status());
        assertEquals("Hmph.", ok.reply());
        assertEquals("look_at", ok.action().type());
        assertEquals(42, ok.remaining());

        BrainClient.ChatResult badAction = BrainClient.parseChatBody(200,
                "{\"reply\":\"Fine.\",\"action\":{\"type\":\"give_item\"},\"remaining\":-1}");
        assertEquals(200, badAction.status());
        assertNull(badAction.action());
    }

    @Test
    void malformedOrErrorChatDoesNotLookLikeSuccess() {
        assertEquals(-1, BrainClient.parseChatBody(200, "{not json").status());
        assertEquals(-1, BrainClient.parseChatBody(200, "[]").status());
        BrainClient.ChatResult limited = BrainClient.parseChatBody(429, "{\"detail\":\"rate limited\"}");
        assertEquals(429, limited.status());
        assertNull(limited.reply());
    }

    @Test
    void parsesSummaryAndFacts() {
        BrainClient.SummarizeResult res = BrainClient.parseSummaryBody(200,
                "{\"summary\":\"We talked.\",\"facts\":[\"a\",\"b\"]}");
        assertEquals(200, res.status());
        assertEquals("We talked.", res.summary());
        assertEquals(List.of("a", "b"), res.facts());
        assertEquals(401, BrainClient.parseSummaryBody(401, "{}").status());
        assertEquals(-1, BrainClient.parseSummaryBody(200, "nope").status());
    }

    @Test
    void parsesLicense() {
        BrainClient.LicenseResult lic = BrainClient.parseLicenseBody(200,
                "{\"tier\":\"pro_hosted\",\"lines_used\":5,\"lines_limit\":15000,\"reset_at\":\"2027-01-01T00:00:00Z\"}");
        assertEquals(200, lic.status());
        assertEquals("pro_hosted", lic.tier());
        assertEquals(5, lic.linesUsed());
        assertEquals(15000, lic.linesLimit());
        assertEquals("2027-01-01T00:00:00Z", lic.resetAt());
        assertEquals(-1, BrainClient.parseLicenseBody(200, "junk").status());
        assertEquals(401, BrainClient.parseLicenseBody(401, "{}").status());
    }

    @Test
    void playerHashIsStableHex() {
        String a = ChatService.hashPlayer(UUID.fromString("ad077ebc-226d-3e98-8162-26cfcd17bf22"));
        String b = ChatService.hashPlayer(UUID.fromString("ad077ebc-226d-3e98-8162-26cfcd17bf22"));
        assertEquals(a, b);
        assertTrue(a.matches("[0-9a-f]{16}"));
    }

    @Test
    void mergeFactsPreservesExistingWhenSummaryOmitsFacts() {
        List<String> existing = List.of("Adam gave me two diamonds", "Adam hit me");
        assertEquals(existing, ChatService.mergeFacts(existing, List.of()));
        assertEquals(existing, ChatService.mergeFacts(existing, null));
        List<String> updated = List.of("Adam apologized");
        assertEquals(updated, ChatService.mergeFacts(existing, updated));
        assertEquals(List.of(), ChatService.mergeFacts(null, List.of()));
    }
}
