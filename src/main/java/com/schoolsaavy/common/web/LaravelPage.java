package com.schoolsaavy.common.web;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import org.springframework.data.domain.Page;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Byte-for-byte reproduction of Laravel's {@code LengthAwarePaginator::toArray()}.
 *
 * <p>Spring Data's default {@code Page} serialization is structurally different
 * (it emits {@code content}, {@code pageable}, {@code numberOfElements}, …).
 * Every paginated endpoint in the PHP application returns the Laravel shape, and
 * Phase 6 of the migration brief forbids changing it — so list endpoints return
 * this type instead of {@code Page}.
 *
 * <p>Property order matches PHP's associative-array insertion order exactly:
 * <pre>
 * current_page, data, first_page_url, from, last_page, last_page_url,
 * links, next_page_url, path, per_page, prev_page_url, to, total
 * </pre>
 *
 * <p>Note that Laravel pages are <strong>1-indexed</strong> while Spring's
 * {@code Pageable} is 0-indexed; {@link #from(Page, String, Map, Function)}
 * performs the conversion.
 */
@JsonInclude(JsonInclude.Include.ALWAYS)
@JsonPropertyOrder({
        "current_page", "data", "first_page_url", "from", "last_page", "last_page_url",
        "links", "next_page_url", "path", "per_page", "prev_page_url", "to", "total"
})
public class LaravelPage<T> {

    /** Laravel's default {@code $onEachSide} for the pagination link window. */
    private static final int ON_EACH_SIDE = 3;

    /** Values of {@code lang/en/pagination.php} in a stock Laravel install. */
    private static final String PREVIOUS_LABEL = "&laquo; Previous";
    private static final String NEXT_LABEL = "Next &raquo;";
    private static final String ELLIPSIS_LABEL = "...";

    @JsonProperty("current_page") private final int currentPage;
    @JsonProperty("data") private final List<T> data;
    @JsonProperty("first_page_url") private final String firstPageUrl;
    @JsonProperty("from") private final Integer from;
    @JsonProperty("last_page") private final int lastPage;
    @JsonProperty("last_page_url") private final String lastPageUrl;
    @JsonProperty("links") private final List<Link> links;
    @JsonProperty("next_page_url") private final String nextPageUrl;
    @JsonProperty("path") private final String path;
    @JsonProperty("per_page") private final int perPage;
    @JsonProperty("prev_page_url") private final String prevPageUrl;
    @JsonProperty("to") private final Integer to;
    @JsonProperty("total") private final long total;

    private LaravelPage(int currentPage, List<T> data, String firstPageUrl, Integer from,
                        int lastPage, String lastPageUrl, List<Link> links, String nextPageUrl,
                        String path, int perPage, String prevPageUrl, Integer to, long total) {
        this.currentPage = currentPage;
        this.data = data;
        this.firstPageUrl = firstPageUrl;
        this.from = from;
        this.lastPage = lastPage;
        this.lastPageUrl = lastPageUrl;
        this.links = links;
        this.nextPageUrl = nextPageUrl;
        this.path = path;
        this.perPage = perPage;
        this.prevPageUrl = prevPageUrl;
        this.to = to;
        this.total = total;
    }

    /** A single entry of Laravel's {@code links} array. */
    @JsonPropertyOrder({"url", "label", "active"})
    public record Link(
            @JsonProperty("url") String url,
            @JsonProperty("label") String label,
            @JsonProperty("active") boolean active
    ) {}

    /**
     * Builds a Laravel-shaped page from a Spring {@link Page}, mapping each
     * element through {@code mapper} (entity -> response DTO).
     *
     * @param page       the Spring page (0-indexed)
     * @param path       request URL without query string, e.g. {@code https://api/students}
     * @param query      query parameters to preserve in generated links, minus {@code page}
     * @param mapper     element transform
     */
    public static <E, T> LaravelPage<T> from(Page<E> page, String path,
                                             Map<String, String> query,
                                             Function<E, T> mapper) {
        List<T> items = page.getContent().stream().map(mapper).toList();
        return build(items, page.getTotalElements(), page.getSize(),
                page.getNumber() + 1, path, query);
    }

    /** Overload for pages whose content is already in response shape. */
    public static <T> LaravelPage<T> from(Page<T> page, String path, Map<String, String> query) {
        return build(page.getContent(), page.getTotalElements(), page.getSize(),
                page.getNumber() + 1, path, query);
    }

    /**
     * Builds a page from a pre-sliced list. Mirrors Laravel's manual
     * {@code new LengthAwarePaginator(...)} construction, which
     * {@code FeeManagementService::getConsolidatedStudentDues} relies on.
     *
     * @param currentPage 1-indexed, as in Laravel
     */
    public static <T> LaravelPage<T> of(List<T> items, long total, int perPage,
                                        int currentPage, String path, Map<String, String> query) {
        return build(items, total, perPage, currentPage, path, query);
    }

    private static <T> LaravelPage<T> build(List<T> items, long total, int perPage,
                                            int currentPage, String path,
                                            Map<String, String> query) {
        int safePerPage = Math.max(perPage, 1);
        int lastPage = Math.max((int) Math.ceil((double) total / safePerPage), 1);

        // Laravel returns null for from/to when the page holds no items.
        Integer from = items.isEmpty() ? null : (currentPage - 1) * safePerPage + 1;
        Integer to = items.isEmpty() ? null : (currentPage - 1) * safePerPage + items.size();

        String prevUrl = currentPage > 1 ? url(path, query, currentPage - 1) : null;
        String nextUrl = currentPage < lastPage ? url(path, query, currentPage + 1) : null;

        return new LaravelPage<>(
                currentPage,
                items,
                url(path, query, 1),
                from,
                lastPage,
                url(path, query, lastPage),
                buildLinks(path, query, currentPage, lastPage, prevUrl, nextUrl),
                nextUrl,
                path,
                safePerPage,
                prevUrl,
                to,
                total
        );
    }

    /**
     * Reproduces {@code AbstractPaginator::linkCollection()}: a "Previous" entry,
     * the windowed page elements (with {@code ...} separators), then "Next".
     */
    private static List<Link> buildLinks(String path, Map<String, String> query,
                                         int currentPage, int lastPage,
                                         String prevUrl, String nextUrl) {
        List<Link> links = new ArrayList<>();
        links.add(new Link(prevUrl, PREVIOUS_LABEL, false));

        for (Object element : windowElements(currentPage, lastPage)) {
            if (element instanceof String) {           // the "..." separator
                links.add(new Link(null, ELLIPSIS_LABEL, false));
            } else {
                @SuppressWarnings("unchecked")
                List<Integer> range = (List<Integer>) element;
                for (Integer p : range) {
                    links.add(new Link(url(path, query, p), String.valueOf(p), currentPage == p));
                }
            }
        }

        links.add(new Link(nextUrl, NEXT_LABEL, false));
        return links;
    }

    /**
     * Reproduces {@code UrlWindow::make()} + {@code AbstractPaginator::elements()}.
     * Returns a list whose entries are either {@code List<Integer>} page ranges
     * or the literal {@code "..."} separator string.
     */
    private static List<Object> windowElements(int currentPage, int lastPage) {
        List<Object> elements = new ArrayList<>();

        // Small result sets render every page number, with no elision.
        if (lastPage < (ON_EACH_SIDE * 2) + 8) {
            elements.add(range(1, lastPage));
            return elements;
        }

        int window = ON_EACH_SIDE + 4;

        if (currentPage <= window) {
            elements.add(range(1, window + ON_EACH_SIDE));
            elements.add(ELLIPSIS_LABEL);
            elements.add(range(lastPage - 1, lastPage));
        } else if (currentPage > (lastPage - window)) {
            elements.add(range(1, 2));
            elements.add(ELLIPSIS_LABEL);
            elements.add(range(lastPage - (window + ON_EACH_SIDE), lastPage));
        } else {
            elements.add(range(1, 2));
            elements.add(ELLIPSIS_LABEL);
            elements.add(range(currentPage - ON_EACH_SIDE, currentPage + ON_EACH_SIDE));
            elements.add(ELLIPSIS_LABEL);
            elements.add(range(lastPage - 1, lastPage));
        }
        return elements;
    }

    private static List<Integer> range(int start, int end) {
        List<Integer> out = new ArrayList<>();
        for (int i = Math.max(start, 1); i <= end; i++) {
            out.add(i);
        }
        return out;
    }

    /**
     * Reproduces {@code AbstractPaginator::url()} — existing query parameters are
     * emitted first, then {@code page}, matching PHP's {@code array_merge} order.
     */
    private static String url(String path, Map<String, String> query, int page) {
        int safePage = Math.max(page, 1);

        Map<String, String> params = new LinkedHashMap<>();
        if (query != null) {
            query.forEach((k, v) -> {
                if (!"page".equals(k) && v != null) {
                    params.put(k, v);
                }
            });
        }
        params.put("page", String.valueOf(safePage));

        StringBuilder sb = new StringBuilder(path);
        sb.append(path.contains("?") ? '&' : '?');

        boolean first = true;
        for (Map.Entry<String, String> e : params.entrySet()) {
            if (!first) {
                sb.append('&');
            }
            sb.append(encode(e.getKey())).append('=').append(encode(e.getValue()));
            first = false;
        }
        return sb.toString();
    }

    /** PHP's {@code Arr::query} uses RFC3986, where a space is {@code %20}, not {@code +}. */
    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }

    // --- accessors (Jackson uses the fields; these exist for tests/consumers) ---
    public int getCurrentPage() { return currentPage; }
    public List<T> getData() { return data; }
    public String getFirstPageUrl() { return firstPageUrl; }
    public Integer getFrom() { return from; }
    public int getLastPage() { return lastPage; }
    public String getLastPageUrl() { return lastPageUrl; }
    public List<Link> getLinks() { return links; }
    public String getNextPageUrl() { return nextPageUrl; }
    public String getPath() { return path; }
    public int getPerPage() { return perPage; }
    public String getPrevPageUrl() { return prevPageUrl; }
    public Integer getTo() { return to; }
    public long getTotal() { return total; }
}
