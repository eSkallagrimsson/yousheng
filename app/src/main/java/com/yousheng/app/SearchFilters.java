package com.yousheng.app;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/** 搜索结果筛选与排序的纯逻辑，便于单元测试。 */
public final class SearchFilters {
    private SearchFilters() {}

    public static List<Track> apply(List<Track> input, String source, int durFilter,
                                    int sort, Function<String, String> sourceName) {
        List<Track> view = new ArrayList<>();
        if (input != null) {
            for (Track t : input) {
                if (t == null) continue;
                if (source != null && !source.isEmpty() && !source.equals(t.source)) continue;
                int d = t.duration;
                if (durFilter == 1 && !(d > 0 && d < 180)) continue;
                if (durFilter == 2 && !(d >= 180 && d <= 360)) continue;
                if (durFilter == 3 && !(d > 360)) continue;
                view.add(t);
            }
        }
        if (sort == 1) {
            view.sort((a, b) -> String.valueOf(a.title).compareToIgnoreCase(String.valueOf(b.title)));
        } else if (sort == 2) {
            view.sort((a, b) -> Integer.compare(a.duration, b.duration));
        } else if (sort == 3) {
            view.sort((a, b) -> Integer.compare(b.duration, a.duration));
        } else if (sort == 4) {
            Function<String, String> names = sourceName == null ? Function.identity() : sourceName;
            view.sort((a, b) -> String.valueOf(names.apply(a.source))
                    .compareTo(String.valueOf(names.apply(b.source))));
        }
        return view;
    }
}
