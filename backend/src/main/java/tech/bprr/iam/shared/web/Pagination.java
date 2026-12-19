package tech.bprr.iam.shared.web;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

/** Bounded pagination: clients cannot request unbounded pages. */
public final class Pagination {

    public static final int MAX_SIZE = 200;

    private Pagination() {
    }

    public static Pageable of(int page, int size, Sort sort) {
        return PageRequest.of(Math.max(page, 0), Math.clamp(size, 1, MAX_SIZE), sort);
    }
}
