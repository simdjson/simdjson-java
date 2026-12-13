package org.simdjson;

import java.util.Arrays;

class JsonIterator {

    private static final int OBJECT_BEGIN = 0;
    private static final int ARRAY_BEGIN = 1;
    private static final int DOCUMENT_END = 2;
    private static final int OBJECT_FIELD = 3;
    private static final int OBJECT_CONTINUE = 4;
    private static final int SCOPE_END = 5;
    private static final int ARRAY_CONTINUE = 6;
    private static final int ARRAY_VALUE = 7;

    private final TapeBuilder tapeBuilder;
    private final BitIndexes indexer;
    private final boolean[] isArray;
    private final int maxDepth;

    JsonIterator(BitIndexes indexer, byte[] stringBuffer, int capacity, int maxDepth, int padding) {
        // Rejected before the root slot is added, so that the depth stacks can never end up empty or negative.
        if (maxDepth < 0 || maxDepth == Integer.MAX_VALUE) {
            throw new IllegalArgumentException("maxDepth must be between 0 and " + (Integer.MAX_VALUE - 1) + ": " + maxDepth);
        }
        this.indexer = indexer;
        this.maxDepth = maxDepth;
        // Index 0 is reserved for the document root, so maxDepth nested containers need maxDepth + 1 slots.
        this.isArray = new boolean[maxDepth + 1];
        this.tapeBuilder = new TapeBuilder(capacity, maxDepth + 1, padding, stringBuffer);
    }

    JsonValue walkDocument(byte[] buffer, int len) {
        if (indexer.isEnd()) {
            throw new JsonParsingException("No structural element found.");
        }

        tapeBuilder.visitDocumentStart();

        int depth = 0;
        int state;

        int idx = indexer.getAndAdvance();
        switch (buffer[idx]) {
            case '{' -> {
                if (buffer[indexer.getLast()] != '}') {
                    throw new JsonParsingException("Unclosed object. Missing '}' for starting '{'.");
                }
                if (buffer[indexer.peek()] == '}') {
                    indexer.advance();
                    visitEmptyObject(depth);
                    state = DOCUMENT_END;
                } else {
                    state = OBJECT_BEGIN;
                }
            }
            case '[' -> {
                if (buffer[indexer.getLast()] != ']') {
                    throw new JsonParsingException("Unclosed array. Missing ']' for starting '['.");
                }
                if (buffer[indexer.peek()] == ']') {
                    indexer.advance();
                    visitEmptyArray(depth);
                    state = DOCUMENT_END;
                } else {
                    state = ARRAY_BEGIN;
                }
            }
            default -> {
                tapeBuilder.visitRootPrimitive(buffer, idx, len);
                state = DOCUMENT_END;
            }
        }

        while (state != DOCUMENT_END) {
            if (state == OBJECT_BEGIN) {
                depth++;
                checkDepth(depth);
                isArray[depth] = false;
                tapeBuilder.visitObjectStart(depth);

                int keyIdx = indexer.getAndAdvance();
                if (buffer[keyIdx] != '"') {
                    throw new JsonParsingException("Object does not start with a key");
                }
                tapeBuilder.incrementCount(depth);
                tapeBuilder.visitKey(buffer, keyIdx);
                state = OBJECT_FIELD;
            }

            if (state == OBJECT_FIELD) {
                if (buffer[indexer.getAndAdvance()] != ':') {
                    throw new JsonParsingException("Missing colon after key in object");
                }
                idx = indexer.getAndAdvance();
                switch (buffer[idx]) {
                    case '{' -> {
                        if (buffer[indexer.peek()] == '}') {
                            indexer.advance();
                            visitEmptyObject(depth);
                            state = OBJECT_CONTINUE;
                        } else {
                            state = OBJECT_BEGIN;
                        }
                    }
                    case '[' -> {
                        if (buffer[indexer.peek()] == ']') {
                            indexer.advance();
                            visitEmptyArray(depth);
                            state = OBJECT_CONTINUE;
                        } else {
                            state = ARRAY_BEGIN;
                        }
                    }
                    default -> {
                        tapeBuilder.visitPrimitive(buffer, idx);
                        state = OBJECT_CONTINUE;
                    }
                }
            }

            if (state == OBJECT_CONTINUE) {
                switch (buffer[indexer.getAndAdvance()]) {
                    case ',' -> {
                        tapeBuilder.incrementCount(depth);
                        int keyIdx = indexer.getAndAdvance();
                        if (buffer[keyIdx] != '"') {
                            throw new JsonParsingException("Key string missing at beginning of field in object");
                        }
                        tapeBuilder.visitKey(buffer, keyIdx);
                        state = OBJECT_FIELD;
                    }
                    case '}' -> {
                        tapeBuilder.visitObjectEnd(depth);
                        state = SCOPE_END;
                    }
                    default -> throw new JsonParsingException("No comma between object fields");
                }
            }

            if (state == SCOPE_END) {
                depth--;
                if (depth == 0) {
                    state = DOCUMENT_END;
                } else if (isArray[depth]) {
                    state = ARRAY_CONTINUE;
                } else {
                    state = OBJECT_CONTINUE;
                }
            }

            if (state == ARRAY_BEGIN) {
                depth++;
                checkDepth(depth);
                isArray[depth] = true;
                tapeBuilder.visitArrayStart(depth);
                tapeBuilder.incrementCount(depth);
                state = ARRAY_VALUE;
            }

            if (state == ARRAY_VALUE) {
                idx = indexer.getAndAdvance();
                switch (buffer[idx]) {
                    case '{' -> {
                        if (buffer[indexer.peek()] == '}') {
                            indexer.advance();
                            visitEmptyObject(depth);
                            state = ARRAY_CONTINUE;
                        } else {
                            state = OBJECT_BEGIN;
                        }
                    }
                    case '[' -> {
                        if (buffer[indexer.peek()] == ']') {
                            indexer.advance();
                            visitEmptyArray(depth);
                            state = ARRAY_CONTINUE;
                        } else {
                            state = ARRAY_BEGIN;
                        }
                    }
                    default -> {
                        tapeBuilder.visitPrimitive(buffer, idx);
                        state = ARRAY_CONTINUE;
                    }
                }
            }

            if (state == ARRAY_CONTINUE) {
                switch (buffer[indexer.getAndAdvance()]) {
                    case ',' -> {
                        tapeBuilder.incrementCount(depth);
                        state = ARRAY_VALUE;
                    }
                    case ']' -> {
                        tapeBuilder.visitArrayEnd(depth);
                        state = SCOPE_END;
                    }
                    default -> throw new JsonParsingException("Missing comma between array values");
                }
            }
        }
        tapeBuilder.visitDocumentEnd();

        if (!indexer.isEnd()) {
            throw new JsonParsingException("More than one JSON value at the root of the document, or extra characters at the end of the JSON!");
        }
        return tapeBuilder.createJsonValue(buffer);
    }

    void reset() {
        tapeBuilder.reset();
        Arrays.fill(isArray, false);
    }

    private void checkDepth(int depth) {
        if (depth > maxDepth) {
            throw new JsonParsingException("The JSON document exceeds the maximum depth of " + maxDepth + ".");
        }
    }

    // Empty containers are written directly to the tape instead of being pushed onto the depth stacks,
    // but they still count towards the depth limit, so that it cannot be exceeded by nesting them.
    private void visitEmptyObject(int depth) {
        checkDepth(depth + 1);
        tapeBuilder.visitEmptyObject();
    }

    private void visitEmptyArray(int depth) {
        checkDepth(depth + 1);
        tapeBuilder.visitEmptyArray();
    }
}
