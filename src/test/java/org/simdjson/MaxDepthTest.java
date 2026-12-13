package org.simdjson;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Iterator;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.simdjson.testutils.SimdJsonAssertions.assertThat;
import static org.simdjson.testutils.TestUtils.toUtf8;

public class MaxDepthTest {

    private static final int CAPACITY = 4096;
    private static final int DEFAULT_MAX_DEPTH = 1024;

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 2, 3, 4, 17, 64})
    public void arraysNestedAtMaxDepth(int maxDepth) {
        // given
        SimdJsonParser parser = new SimdJsonParser(CAPACITY, maxDepth);
        byte[] json = toUtf8("[".repeat(maxDepth) + "1" + "]".repeat(maxDepth));

        // when
        JsonValue jsonValue = parser.parse(json, json.length);

        // then
        assertThat(leaf(jsonValue).asLong()).isEqualTo(1);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 2, 3, 4, 17, 64})
    public void arraysNestedBeyondMaxDepth(int maxDepth) {
        // given
        SimdJsonParser parser = new SimdJsonParser(CAPACITY, maxDepth);
        byte[] json = toUtf8("[".repeat(maxDepth + 1) + "1" + "]".repeat(maxDepth + 1));

        // when
        JsonParsingException ex = assertThrows(JsonParsingException.class, () -> parser.parse(json, json.length));

        // then
        assertThat(ex)
                .hasMessage("The JSON document exceeds the maximum depth of " + maxDepth + ".");
    }

    @Test
    public void objectsNestedAtMaxDepth() {
        // given
        SimdJsonParser parser = new SimdJsonParser(CAPACITY, 4);
        byte[] json = toUtf8("{\"a\":{\"b\":{\"c\":{\"d\":1}}}}");

        // when
        JsonValue jsonValue = parser.parse(json, json.length);

        // then
        assertThat(field(jsonValue, "a").isObject()).isTrue();
        assertThat(field(field(field(jsonValue, "a"), "b"), "c").isObject()).isTrue();
        assertThat(field(field(field(field(jsonValue, "a"), "b"), "c"), "d").asLong()).isEqualTo(1);
    }

    @Test
    public void objectsNestedBeyondMaxDepth() {
        // given
        SimdJsonParser parser = new SimdJsonParser(CAPACITY, 4);
        byte[] json = toUtf8("{\"a\":{\"b\":{\"c\":{\"d\":{\"e\":1}}}}}");

        // when
        JsonParsingException ex = assertThrows(JsonParsingException.class, () -> parser.parse(json, json.length));

        // then
        assertThat(ex)
                .hasMessage("The JSON document exceeds the maximum depth of 4.");
    }

    @Test
    public void mixedContainersNestedAtMaxDepth() {
        // given
        SimdJsonParser parser = new SimdJsonParser(CAPACITY, 4);
        byte[] json = toUtf8("[{\"a\":[{\"b\":1}]}]");

        // when
        JsonValue jsonValue = parser.parse(json, json.length);

        // then
        assertThat(field(element(field(element(jsonValue), "a")), "b")).isEqualTo(1);
    }

    @Test
    public void mixedContainersNestedBeyondMaxDepth() {
        // given
        SimdJsonParser parser = new SimdJsonParser(CAPACITY, 4);
        byte[] json = toUtf8("[{\"a\":[{\"b\":[{\"c\":1}]}]}]");

        // when
        JsonParsingException ex = assertThrows(JsonParsingException.class, () -> parser.parse(json, json.length));

        // then
        assertThat(ex)
                .hasMessage("The JSON document exceeds the maximum depth of 4.");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "[[[[]]]]",
            "{\"a\":{\"b\":{\"c\":{}}}}",
            "[[[[]],1]]",
            "[[[{}]]]"
    })
    public void emptyContainersNestedAtMaxDepth(String jsonStr) {
        // given
        SimdJsonParser parser = new SimdJsonParser(CAPACITY, 4);
        byte[] json = toUtf8(jsonStr);

        // when
        JsonValue jsonValue = parser.parse(json, json.length);

        // then
        assertThat(jsonValue.isArray() || jsonValue.isObject()).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "[[[[[]]]]]",
            "{\"a\":{\"b\":{\"c\":{\"d\":{}}}}}",
            "[[[[[]]],1]]",
            "[[[[[{}]]]]]",
            "[[],[[],[[],[[],[[]]]]]]"
    })
    public void emptyContainersNestedBeyondMaxDepth(String jsonStr) {
        // given
        SimdJsonParser parser = new SimdJsonParser(CAPACITY, 4);
        byte[] json = toUtf8(jsonStr);

        // when
        JsonParsingException ex = assertThrows(JsonParsingException.class, () -> parser.parse(json, json.length));

        // then
        assertThat(ex)
                .hasMessage("The JSON document exceeds the maximum depth of 4.");
    }

    @ParameterizedTest
    @ValueSource(strings = {"1", "-1.5", "\"a\"", "true", "false", "null"})
    public void rootPrimitivesAreAcceptedWhenMaxDepthIsZero(String jsonStr) {
        // given
        SimdJsonParser parser = new SimdJsonParser(CAPACITY, 0);
        byte[] json = toUtf8(jsonStr);

        // when
        JsonValue jsonValue = parser.parse(json, json.length);

        // then
        assertThat(jsonValue.isArray()).isFalse();
        assertThat(jsonValue.isObject()).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"[]", "{}", "[1]", "{\"a\":1}", "[[]]", "{\"a\":{}}"})
    public void containersAreRejectedWhenMaxDepthIsZero(String jsonStr) {
        // given
        SimdJsonParser parser = new SimdJsonParser(CAPACITY, 0);
        byte[] json = toUtf8(jsonStr);

        // when
        JsonParsingException ex = assertThrows(JsonParsingException.class, () -> parser.parse(json, json.length));

        // then
        assertThat(ex)
                .hasMessage("The JSON document exceeds the maximum depth of 0.");
    }

    @Test
    public void siblingContainersDoNotAccumulateDepth() {
        // given
        SimdJsonParser parser = new SimdJsonParser(CAPACITY, 3);
        byte[] json = toUtf8("[[1],[2],{\"a\":[3]},[[4],[5]]]");

        // when
        JsonValue jsonValue = parser.parse(json, json.length);

        // then
        assertThat(jsonValue.getSize()).isEqualTo(4);
        assertThat(leaf(element(jsonValue))).isEqualTo(1);
        assertThat(leaf(field(element(jsonValue, 2), "a"))).isEqualTo(3);
        assertThat(leaf(element(element(jsonValue, 3)))).isEqualTo(4);
    }

    @Test
    public void defaultMaxDepthIsAccepted() {
        // given
        SimdJsonParser parser = new SimdJsonParser();
        byte[] json = toUtf8("[".repeat(DEFAULT_MAX_DEPTH) + "1" + "]".repeat(DEFAULT_MAX_DEPTH));

        // when
        JsonValue jsonValue = parser.parse(json, json.length);

        // then
        assertThat(leaf(jsonValue).asLong()).isEqualTo(1);
    }

    @Test
    public void defaultMaxDepthIsExceeded() {
        // given
        SimdJsonParser parser = new SimdJsonParser();
        byte[] json = toUtf8("[".repeat(DEFAULT_MAX_DEPTH + 1) + "1" + "]".repeat(DEFAULT_MAX_DEPTH + 1));

        // when
        JsonParsingException ex = assertThrows(JsonParsingException.class, () -> parser.parse(json, json.length));

        // then
        assertThat(ex)
                .hasMessage("The JSON document exceeds the maximum depth of " + DEFAULT_MAX_DEPTH + ".");
    }

    @Test
    public void parserIsReusableAfterDepthIsExceeded() {
        // given
        SimdJsonParser parser = new SimdJsonParser(CAPACITY, 4);
        byte[] tooDeep = toUtf8("[[[[[1]]]]]");
        byte[] atMaxDepth = toUtf8("[[[[2]]]]");
        byte[] rootPrimitive = toUtf8("3");

        // when
        assertThrows(JsonParsingException.class, () -> parser.parse(tooDeep, tooDeep.length));
        JsonValue atMaxDepthValue = parser.parse(atMaxDepth, atMaxDepth.length);

        // then
        assertThat(leaf(atMaxDepthValue).asLong()).isEqualTo(2);

        // when
        assertThrows(JsonParsingException.class, () -> parser.parse(tooDeep, tooDeep.length));
        JsonValue rootPrimitiveValue = parser.parse(rootPrimitive, rootPrimitive.length);

        // then
        assertThat(rootPrimitiveValue.asLong()).isEqualTo(3);
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, -2, Integer.MIN_VALUE})
    public void negativeMaxDepthIsRejected(int maxDepth) {
        // when
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () -> new SimdJsonParser(CAPACITY, maxDepth));

        // then
        assertThat(ex)
                .hasMessage("maxDepth must be between 0 and " + (Integer.MAX_VALUE - 1) + ": " + maxDepth);
    }

    @Test
    public void maxDepthThatOverflowsTheDepthStackIsRejected() {
        // when
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () -> new SimdJsonParser(CAPACITY, Integer.MAX_VALUE));

        // then
        assertThat(ex)
                .hasMessage("maxDepth must be between 0 and " + (Integer.MAX_VALUE - 1) + ": " + Integer.MAX_VALUE);
    }

    private static JsonValue leaf(JsonValue value) {
        while (value.isArray()) {
            value = element(value);
        }
        return value;
    }

    private static JsonValue element(JsonValue array) {
        return element(array, 0);
    }

    private static JsonValue element(JsonValue array, int index) {
        Iterator<JsonValue> it = array.arrayIterator();
        JsonValue element = null;
        for (int i = 0; i <= index; i++) {
            assertThat(it.hasNext()).isTrue();
            element = it.next();
        }
        return element;
    }

    private static JsonValue field(JsonValue object, String key) {
        Iterator<Map.Entry<String, JsonValue>> it = object.objectIterator();
        assertThat(it.hasNext()).isTrue();
        Map.Entry<String, JsonValue> field = it.next();
        assertThat(field.getKey()).isEqualTo(key);
        return field.getValue();
    }
}
