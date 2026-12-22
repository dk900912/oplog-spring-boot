package io.github.dk900912.oplog.diff;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;

class DefaultTextDiffFormatterTest {

    private final DefaultTextDiffFormatter formatter = new DefaultTextDiffFormatter();

    @Test
    void shouldFormatAddedRemovedAndChangedItems() {
        List<FieldDiff> diffs = List.of(
                new FieldDiff("name", "name", "名称", ChangeType.CHANGED, "旧", "新", null, null),
                new FieldDiff("tag", "tag", "标签", ChangeType.ADDED, null, "prod", null, null),
                new FieldDiff("memo", "memo", "", ChangeType.REMOVED, "临时", null, null, null)
        );

        String text = formatter.format(diffs);
        assertThat(text).isEqualTo("名称由「旧」修改为「新」；标签新增「prod」；memo移除「临时」");
    }

    @Test
    void shouldFormatNullValuesInChinese() {
        List<FieldDiff> diffs = List.of(
                new FieldDiff("name", "name", "名称", ChangeType.CHANGED, null, null, null, null)
        );

        assertThat(formatter.format(diffs)).isEqualTo("名称由「空」修改为「空」");
    }

    @Test
    void shouldFormatEnglishLocaleAndFactory() {
        List<FieldDiff> diffs = List.of(
                new FieldDiff("name", "name", "Name", ChangeType.CHANGED, "old", "new", null, null),
                new FieldDiff("tag", "tag", "Tag", ChangeType.ADDED, null, "prod", null, null),
                new FieldDiff("memo", "memo", "", ChangeType.REMOVED, "temp", null, null, null),
                new FieldDiff("empty", "empty", "Note", ChangeType.ADDED, null, null, null, null)
        );

        String expected = "Name changed from \"old\" to \"new\", Tag added \"prod\", memo removed \"temp\", Note added \"empty\"";
        assertThat(DefaultTextDiffFormatter.english().format(diffs)).isEqualTo(expected);
        assertThat(new DefaultTextDiffFormatter(Locale.US).format(diffs)).isEqualTo(expected);
    }

    @Test
    void shouldSupportCustomDelimiterAndNonEnglishFallback() {
        List<FieldDiff> diffs = List.of(
                new FieldDiff("a", "a", "A", ChangeType.ADDED, null, "1", null, null),
                new FieldDiff("b", "b", "B", ChangeType.REMOVED, "2", null, null, null)
        );

        DefaultTextDiffFormatter englishSemicolon = new DefaultTextDiffFormatter(Locale.ENGLISH, "; ");
        assertThat(englishSemicolon.format(diffs)).isEqualTo("A added \"1\"; B removed \"2\"");

        DefaultTextDiffFormatter chinesePipe = new DefaultTextDiffFormatter(Locale.JAPANESE, " | ");
        assertThat(chinesePipe.format(diffs)).isEqualTo("A新增「1」 | B移除「2」");
    }

    @Test
    void shouldReturnEmptyStringWhenNoDiffs() {
        assertThat(formatter.format(List.of())).isEmpty();
        assertThat(formatter.format(null)).isEmpty();
        assertThat(DefaultTextDiffFormatter.english().format(List.of())).isEmpty();
    }
}
