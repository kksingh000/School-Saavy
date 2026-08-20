package com.schoolsaavy.common.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Contract tests for the Laravel pagination shape.
 *
 * <p>Expected values are taken from Laravel's
 * {@code LengthAwarePaginator::toArray()} and {@code UrlWindow}. Any drift here
 * is a breaking API change for every list endpoint, so these assertions are
 * deliberately literal.
 */
class LaravelPageTest {

    private static final String PATH = "https://api.schoolsaavy.test/api/students";
    private final ObjectMapper mapper = new ObjectMapper();

    private JsonNode serialize(LaravelPage<?> page) throws Exception {
        return mapper.readTree(mapper.writeValueAsString(page));
    }

    @Nested
    @DisplayName("JSON structure")
    class Structure {

        @Test
        @DisplayName("emits Laravel's 13 keys in PHP's insertion order")
        void keyOrder() throws Exception {
            var page = LaravelPage.of(List.of("a", "b"), 2, 15, 1, PATH, Map.of());

            List<String> keys = new java.util.ArrayList<>();
            mapper.readTree(mapper.writeValueAsString(page)).fieldNames().forEachRemaining(keys::add);

            assertThat(keys).containsExactly(
                    "current_page", "data", "first_page_url", "from", "last_page",
                    "last_page_url", "links", "next_page_url", "path", "per_page",
                    "prev_page_url", "to", "total");
        }

        @Test
        @DisplayName("nulls are emitted, never omitted")
        void nullsArePresent() throws Exception {
            var page = LaravelPage.of(List.of(), 0, 15, 1, PATH, Map.of());
            JsonNode json = serialize(page);

            // Laravel emits these keys with null values on an empty result set.
            assertThat(json.has("from")).isTrue();
            assertThat(json.get("from").isNull()).isTrue();
            assertThat(json.get("to").isNull()).isTrue();
            assertThat(json.get("prev_page_url").isNull()).isTrue();
            assertThat(json.get("next_page_url").isNull()).isTrue();
        }
    }

    @Nested
    @DisplayName("Counters")
    class Counters {

        @Test
        @DisplayName("from/to are 1-indexed positions within the overall result set")
        void fromAndTo() {
            var page2 = LaravelPage.of(items(15), 50, 15, 2, PATH, Map.of());

            assertThat(page2.getFrom()).isEqualTo(16);
            assertThat(page2.getTo()).isEqualTo(30);
            assertThat(page2.getLastPage()).isEqualTo(4);   // ceil(50/15)
        }

        @Test
        @DisplayName("a partial final page reports the real item count, not per_page")
        void partialLastPage() {
            var page4 = LaravelPage.of(items(5), 50, 15, 4, PATH, Map.of());

            assertThat(page4.getFrom()).isEqualTo(46);
            assertThat(page4.getTo()).isEqualTo(50);
        }

        @Test
        @DisplayName("an empty result set still reports last_page = 1, as Laravel does")
        void emptyResultSet() {
            var page = LaravelPage.of(List.of(), 0, 15, 1, PATH, Map.of());

            assertThat(page.getLastPage()).isEqualTo(1);
            assertThat(page.getTotal()).isZero();
            assertThat(page.getFrom()).isNull();
            assertThat(page.getTo()).isNull();
        }
    }

    @Nested
    @DisplayName("URL generation")
    class Urls {

        @Test
        @DisplayName("prev is null on the first page, next is null on the last")
        void boundaries() {
            var first = LaravelPage.of(items(15), 50, 15, 1, PATH, Map.of());
            var last = LaravelPage.of(items(5), 50, 15, 4, PATH, Map.of());

            assertThat(first.getPrevPageUrl()).isNull();
            assertThat(first.getNextPageUrl()).isEqualTo(PATH + "?page=2");
            assertThat(last.getPrevPageUrl()).isEqualTo(PATH + "?page=3");
            assertThat(last.getNextPageUrl()).isNull();
        }

        @Test
        @DisplayName("existing query parameters are preserved, with page appended last")
        void preservesQueryParams() {
            // PHP's array_merge($this->query, ['page' => $n]) puts page last.
            var page = LaravelPage.of(items(15), 50, 15, 1, PATH,
                    new java.util.LinkedHashMap<>(Map.of("class_id", "7")));

            assertThat(page.getNextPageUrl()).isEqualTo(PATH + "?class_id=7&page=2");
        }

        @Test
        @DisplayName("a client-supplied page parameter is replaced, not duplicated")
        void doesNotDuplicatePageParam() {
            var query = new java.util.LinkedHashMap<String, String>();
            query.put("page", "3");
            query.put("search", "amit");

            var page = LaravelPage.of(items(15), 50, 15, 1, PATH, query);

            assertThat(page.getNextPageUrl()).isEqualTo(PATH + "?search=amit&page=2");
        }

        @Test
        @DisplayName("values are RFC3986-encoded, so spaces become %20 not +")
        void rfc3986Encoding() {
            var page = LaravelPage.of(items(15), 50, 15, 1, PATH,
                    new java.util.LinkedHashMap<>(Map.of("search", "amit kumar")));

            assertThat(page.getNextPageUrl()).contains("search=amit%20kumar");
        }
    }

    @Nested
    @DisplayName("Link window (UrlWindow)")
    class LinkWindow {

        @Test
        @DisplayName("small result sets list every page, wrapped by Previous/Next")
        void smallSliderListsEveryPage() {
            // lastPage 4 < (3*2)+8 = 14, so Laravel emits the small slider.
            var page = LaravelPage.of(items(15), 50, 15, 1, PATH, Map.of());
            var links = page.getLinks();

            assertThat(links).hasSize(6);   // Previous + 4 pages + Next
            assertThat(links.get(0).label()).isEqualTo("&laquo; Previous");
            assertThat(links.get(0).url()).isNull();
            assertThat(links.get(links.size() - 1).label()).isEqualTo("Next &raquo;");
            assertThat(links.subList(1, 5))
                    .extracting(LaravelPage.Link::label)
                    .containsExactly("1", "2", "3", "4");
        }

        @Test
        @DisplayName("exactly one link is marked active, matching current_page")
        void activeFlag() {
            var page = LaravelPage.of(items(15), 50, 15, 2, PATH, Map.of());

            assertThat(page.getLinks()).filteredOn(LaravelPage.Link::active)
                    .extracting(LaravelPage.Link::label)
                    .containsExactly("2");
        }

        @Test
        @DisplayName("large result sets elide with a '...' link near the beginning")
        void slidingWindowNearStart() {
            // 100 pages, current 1 -> first 1..10, '...', 99..100
            var page = LaravelPage.of(items(15), 1500, 15, 1, PATH, Map.of());
            var labels = page.getLinks().stream().map(LaravelPage.Link::label).toList();

            assertThat(page.getLastPage()).isEqualTo(100);
            assertThat(labels).startsWith("&laquo; Previous", "1", "2", "3", "4", "5",
                    "6", "7", "8", "9", "10", "...");
            assertThat(labels).endsWith("99", "100", "Next &raquo;");
        }

        @Test
        @DisplayName("a mid-range page elides on both sides")
        void slidingWindowInMiddle() {
            // 100 pages, current 50 -> 1,2 '...' 47..53 '...' 99,100
            var page = LaravelPage.of(items(15), 1500, 15, 50, PATH, Map.of());
            var labels = page.getLinks().stream().map(LaravelPage.Link::label).toList();

            assertThat(labels).containsExactly(
                    "&laquo; Previous",
                    "1", "2", "...",
                    "47", "48", "49", "50", "51", "52", "53", "...",
                    "99", "100",
                    "Next &raquo;");
        }

        @Test
        @DisplayName("a page near the end elides only on the left")
        void slidingWindowNearEnd() {
            // 100 pages, current 98 -> 1,2 '...' 90..100
            var page = LaravelPage.of(items(15), 1500, 15, 98, PATH, Map.of());
            var labels = page.getLinks().stream().map(LaravelPage.Link::label).toList();

            assertThat(labels).startsWith("&laquo; Previous", "1", "2", "...", "90");
            assertThat(labels).endsWith("100", "Next &raquo;");
            assertThat(labels).filteredOn("..."::equals).hasSize(1);
        }
    }

    @Nested
    @DisplayName("Spring Page adaptation")
    class SpringAdaptation {

        @Test
        @DisplayName("converts Spring's 0-indexed page number to Laravel's 1-indexed")
        void convertsPageIndex() {
            var springPage = new PageImpl<>(items(15), PageRequest.of(1, 15), 50);

            var page = LaravelPage.from(springPage, PATH, Map.of(), s -> s);

            assertThat(springPage.getNumber()).as("Spring is 0-indexed").isEqualTo(1);
            assertThat(page.getCurrentPage()).as("Laravel is 1-indexed").isEqualTo(2);
        }

        @Test
        @DisplayName("applies the element mapper to every item")
        void appliesMapper() {
            var springPage = new PageImpl<>(List.of("a", "b"), PageRequest.of(0, 15), 2);

            var page = LaravelPage.from(springPage, PATH, Map.of(), String::toUpperCase);

            assertThat(page.getData()).containsExactly("A", "B");
        }
    }

    private static List<String> items(int count) {
        return IntStream.range(0, count).mapToObj(i -> "item-" + i).toList();
    }
}
