package ch.sbb.polarion.extension.api_extender.velocity;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class RegexToolTest {

    private final RegexTool regexTool = new RegexTool();

    @Test
    void findMatches_shouldFindSingleMatchWithNoGroups() {
        Map<Integer, String[]> matches = regexTool.findMatches("\\d+", "test123");
        assertEquals(1, matches.size());
        assertArrayEquals(new String[]{"123"}, matches.get(0));
    }

    @Test
    void findMatches_shouldFindMultipleMatchesWithNoGroups() {
        Map<Integer, String[]> matches = regexTool.findMatches("\\d+", "test123and456");
        assertEquals(2, matches.size());
        assertArrayEquals(new String[]{"123"}, matches.get(0));
        assertArrayEquals(new String[]{"456"}, matches.get(1));
    }

    @Test
    void findMatches_shouldFindMatchesWithCapturingGroups() {
        Map<Integer, String[]> matches = regexTool.findMatches("(\\d+)", "test123and456");
        assertEquals(2, matches.size());
        assertArrayEquals(new String[]{"123", "123"}, matches.get(0));
        assertArrayEquals(new String[]{"456", "456"}, matches.get(1));
    }

    @Test
    void findMatches_shouldFindMatchesWithMultipleCapturingGroups() {
        Map<Integer, String[]> matches = regexTool.findMatches("([\\w.]+)@([\\w.]+)", "email@test.com and user@example.org");
        assertEquals(2, matches.size());
        assertArrayEquals(new String[]{"email@test.com", "email", "test.com"}, matches.get(0));
        assertArrayEquals(new String[]{"user@example.org", "user", "example.org"}, matches.get(1));
    }

    @Test
    void findMatches_shouldReturnEmptyMapWhenNoMatches() {
        Map<Integer, String[]> matches = regexTool.findMatches("\\d+", "test_string");
        assertTrue(matches.isEmpty());
    }

    @Test
    void findMatches_shouldHandleEmptyString() {
        Map<Integer, String[]> matches = regexTool.findMatches("\\d+", "");
        assertTrue(matches.isEmpty());
    }

    @Test
    void findMatches_shouldHandleComplexPatternWithGroups() {
        Map<Integer, String[]> matches = regexTool.findMatches(
                "(\\d{2})-(\\d{2})-(\\d{4})",
                "Date1: 23-10-2025 and Date2: 01-12-2024"
        );
        assertEquals(2, matches.size());
        assertArrayEquals(new String[]{"23-10-2025", "23", "10", "2025"}, matches.get(0));
        assertArrayEquals(new String[]{"01-12-2024", "01", "12", "2024"}, matches.get(1));
    }

    @Test
    void findMatches_shouldHandleNestedGroups() {
        Map<Integer, String[]> matches = regexTool.findMatches(
                "((\\w+)@(\\w+)\\.(\\w+))",
                "Contact: user@example.com"
        );
        assertEquals(1, matches.size());
        assertArrayEquals(new String[]{"user@example.com", "user@example.com", "user", "example", "com"}, matches.get(0));
    }

    @Test
    void findMatches_shouldHandlePatternWithNoCapturingGroupsButMultipleMatches() {
        Map<Integer, String[]> matches = regexTool.findMatches("\\b\\w+\\b", "hello world test");
        assertEquals(3, matches.size());
        assertArrayEquals(new String[]{"hello"}, matches.get(0));
        assertArrayEquals(new String[]{"world"}, matches.get(1));
        assertArrayEquals(new String[]{"test"}, matches.get(2));
    }

    @Test
    void findMatches_shouldHandleSpecialCharactersInPattern() {
        Map<Integer, String[]> matches = regexTool.findMatches(
                "\\$([0-9]+\\.[0-9]{2})",
                "Price: $19.99 and $5.50"
        );
        assertEquals(2, matches.size());
        assertArrayEquals(new String[]{"$19.99", "19.99"}, matches.get(0));
        assertArrayEquals(new String[]{"$5.50", "5.50"}, matches.get(1));
    }

    @Test
    void findMatches_shouldHandleEmptyCapturingGroups() {
        Map<Integer, String[]> matches = regexTool.findMatches(
                "(\\d*)(\\w+)",
                "abc 123def"
        );
        assertEquals(2, matches.size());
        assertArrayEquals(new String[]{"abc", "", "abc"}, matches.get(0));
        assertArrayEquals(new String[]{"123def", "123", "def"}, matches.get(1));
    }

    @Test
    void findMatches_shouldReturnNullForUnmatchedOptionalGroup() {
        Map<Integer, String[]> matches = regexTool.findMatches("(a)|(b)", "b");
        assertEquals(1, matches.size());
        assertArrayEquals(new String[]{"b", null, "b"}, matches.get(0));
    }

}
