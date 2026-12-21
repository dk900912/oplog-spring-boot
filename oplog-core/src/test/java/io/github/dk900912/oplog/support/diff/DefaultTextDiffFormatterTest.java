package io.github.dk900912.oplog.support.diff;

import org.junit.jupiter.api.Test;

import java.util.List;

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
    void shouldReturnEmptyStringWhenNoDiffs() {
        assertThat(formatter.format(List.of())).isEmpty();
        assertThat(formatter.format(null)).isEmpty();
    }
}
