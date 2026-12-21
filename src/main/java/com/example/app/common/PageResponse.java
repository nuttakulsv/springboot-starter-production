package com.example.app.common;

import java.util.List;
import java.util.function.Function;
import org.springframework.data.domain.Page;

/** The list shape every paginated endpoint returns: {@code {data: [...], meta: {page, limit, total, totalPages}}}. */
public record PageResponse<T>(List<T> data, Meta meta) {

    public record Meta(int page, int limit, long total, int totalPages) {}

    /** {@code page} is 1-based here, as clients send it. */
    public static <E, T> PageResponse<T> of(Page<E> page, Function<E, T> mapper) {
        return new PageResponse<>(
                page.getContent().stream().map(mapper).toList(),
                new Meta(page.getNumber() + 1, page.getSize(), page.getTotalElements(), page.getTotalPages()));
    }
}
