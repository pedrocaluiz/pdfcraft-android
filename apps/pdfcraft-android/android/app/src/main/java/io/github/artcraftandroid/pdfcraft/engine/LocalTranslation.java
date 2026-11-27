package io.github.artcraftandroid.pdfcraft.engine;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.LongBuffer;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

/** Runs the bundled OptimaMT/en-pt model documented at https://huggingface.co/OptimaMT/en-pt. */
final class LocalTranslation implements AutoCloseable {
    private static final int VOCABULARY_SIZE = 65_001;
    private static final int MAX_INPUT_TOKENS = 192;
    private static final int MAX_OUTPUT_TOKENS = 384;
    private static final int LAYERS = 6;
    private static final long[] EMPTY_CACHE_SHAPE = {1, 8, 0, 64};
    private static final long[] DECODER_INPUT_SHAPE = {1, 1};
    private static final long[] LOGITS_SHAPE = {1, 1, VOCABULARY_SIZE};
    private static final String[] ENCODER_CACHE = cacheNames("encoder");
    private static final String[] DECODER_CACHE = cacheNames("decoder");
    private static final Set<String> DECODER_OUTPUTS = cacheOutputs(false);
    private static final Set<String> FIRST_OUTPUTS = cacheOutputs(true);
    private static final ScheduledExecutorService WATCHDOG =
            Executors.newSingleThreadScheduledExecutor(task -> {
                Thread thread = new Thread(task, "PdfCraft translation timeout");
                thread.setDaemon(true);
                return thread;
            });

    @FunctionalInterface
    interface ModelSource {
        ByteBuffer open(String name) throws IOException;
    }

    private final OrtEnvironment environment = OrtEnvironment.getEnvironment();
    private final OrtSession encoder;
    private final OrtSession decoder;
    private boolean closed;

    LocalTranslation(ModelSource files) throws IOException, OrtException {
        try (OrtSession.SessionOptions options = new OrtSession.SessionOptions()) {
            options.setIntraOpNumThreads(2);
            options.setInterOpNumThreads(1);
            options.setMemoryPatternOptimization(false);
            options.addConfigEntry("session.disable_quant_qdq", "1");
            encoder = open(files, "encoder_model_quantized.onnx", options);
            try {
                decoder = open(files, "decoder_model_merged_quantized.onnx", options);
            } catch (IOException | OrtException | RuntimeException | Error failure) {
                closeAfterFailure(encoder, failure);
                throw failure;
            }
        }
    }

    private OrtSession open(ModelSource files, String name, OrtSession.SessionOptions options)
            throws IOException, OrtException {
        ByteBuffer bytes = files.open(name);
        if (bytes == null || !bytes.isDirect() || !bytes.hasRemaining()) {
            throw new IOException("The translation model data could not be opened.");
        }
        return environment.createSession(bytes.slice(), options);
    }

    /** Returns generated IDs without control tokens. The cancellation flag is read by both threads. */
    synchronized int[] translate(int[] inputIds, int decoderStart, int eos, BooleanSupplier cancelled)
            throws IOException, OrtException {
        if (closed) {
            throw new IllegalStateException("The translation model is closed.");
        }
        if (inputIds.length == 0 || inputIds.length > MAX_INPUT_TOKENS) {
            throw new IOException("The translation input is outside the model's token limit.");
        }
        if (!isToken(decoderStart) || !isToken(eos) || decoderStart == eos) {
            throw new IOException("The translation model has invalid control tokens.");
        }
        long[] ids = new long[inputIds.length];
        long[] mask = new long[inputIds.length];
        for (int i = 0; i < inputIds.length; i++) {
            if (!isToken(inputIds[i])) {
                throw new IOException("The translation input contains an invalid token.");
            }
            ids[i] = inputIds[i];
            mask[i] = 1;
        }
        try (InferenceRun run = new InferenceRun(cancelled)) {
            run.check();
            try (OnnxTensor input = OnnxTensor.createTensor(environment, new long[][] {ids});
                    OnnxTensor attention = OnnxTensor.createTensor(environment, new long[][] {mask})) {
                Map<String, OnnxTensor> encoderInputs = new HashMap<>();
                encoderInputs.put("input_ids", input);
                encoderInputs.put("attention_mask", attention);
                try (OrtSession.Result encoded = encoder.run(encoderInputs, run.options)) {
                    return decode(attention, tensor(encoded, "last_hidden_state"), decoderStart, eos, run);
                }
            } catch (OrtException failure) {
                run.check();
                throw failure;
            }
        }
    }

    private int[] decode(OnnxTensor attention, OnnxTensor encoded, int decoderStart, int eos,
            InferenceRun run) throws IOException, OrtException {
        LongBuffer token = ByteBuffer.allocateDirect(Long.BYTES).order(ByteOrder.nativeOrder())
                .asLongBuffer();
        token.put(0, decoderStart);
        FloatBuffer logits = ByteBuffer.allocateDirect(VOCABULARY_SIZE * Float.BYTES)
                .order(ByteOrder.nativeOrder()).asFloatBuffer();
        try (OnnxTensor input = OnnxTensor.createTensor(environment, token, DECODER_INPUT_SHAPE);
                OnnxTensor scores = OnnxTensor.createTensor(environment, logits, LOGITS_SHAPE);
                OnnxTensor empty = OnnxTensor.createTensor(environment, FloatBuffer.allocate(0),
                        EMPTY_CACHE_SHAPE);
                OnnxTensor firstStep = OnnxTensor.createTensor(environment, new boolean[] {false});
                OnnxTensor cachedStep = OnnxTensor.createTensor(environment, new boolean[] {true})) {
            Map<String, OnnxTensor> feed = new HashMap<>();
            feed.put("input_ids", input);
            feed.put("encoder_attention_mask", attention);
            feed.put("encoder_hidden_states", encoded);
            feed.put("use_cache_branch", firstStep);
            seedCache(feed, ENCODER_CACHE, empty);
            seedCache(feed, DECODER_CACHE, empty);
            Map<String, OnnxTensor> pinned = Collections.singletonMap("logits", scores);

            run.check();
            try (OrtSession.Result first = decoder.run(feed, FIRST_OUTPUTS, pinned, run.options)) {
                // Only the first branch emits real cross-attention caches.
                reuseCache(feed, ENCODER_CACHE, first);
                feed.put("use_cache_branch", cachedStep);
                int[] output = new int[MAX_OUTPUT_TOKENS];
                OrtSession.Result previous = first;
                try {
                    for (int count = 0; count <= output.length; count++) {
                        run.check();
                        int next = greedyToken(logits, decoderStart);
                        if (next == eos) {
                            return Arrays.copyOf(output, count);
                        }
                        if (count == output.length) {
                            break;
                        }
                        output[count] = next;
                        token.put(0, next);
                        reuseCache(feed, DECODER_CACHE, previous);
                        OrtSession.Result consumed = previous;
                        previous = decoder.run(feed, DECODER_OUTPUTS, pinned, run.options);
                        if (consumed != first) {
                            consumed.close();
                        }
                    }
                    throw new IOException("The translation reached the model's output limit.");
                } finally {
                    if (previous != first) {
                        previous.close();
                    }
                }
            }
        }
    }

    private static boolean isToken(int id) {
        return id >= 0 && id < VOCABULARY_SIZE;
    }

    private static int greedyToken(FloatBuffer logits, int decoderStart) throws IOException {
        int best = -1;
        float bestScore = Float.NEGATIVE_INFINITY;
        for (int i = 0; i < VOCABULARY_SIZE; i++) {
            float score = logits.get(i);
            // Marian's generation config suppresses the padding token, which also starts decoding.
            if (i != decoderStart && score > bestScore) {
                bestScore = score;
                best = i;
            }
        }
        if (best == -1 || !Float.isFinite(bestScore)) {
            throw new IOException("The translation model produced invalid scores.");
        }
        return best;
    }

    private static String[] cacheNames(String attention) {
        String[] names = new String[LAYERS * 2];
        for (int layer = 0; layer < LAYERS; layer++) {
            names[layer * 2] = layer + "." + attention + ".key";
            names[layer * 2 + 1] = layer + "." + attention + ".value";
        }
        return names;
    }

    private static Set<String> cacheOutputs(boolean includeEncoder) {
        Set<String> outputs = new LinkedHashSet<>();
        for (String name : DECODER_CACHE) {
            outputs.add("present." + name);
        }
        if (includeEncoder) {
            for (String name : ENCODER_CACHE) {
                outputs.add("present." + name);
            }
        }
        return outputs;
    }

    private static void seedCache(Map<String, OnnxTensor> inputs, String[] names, OnnxTensor empty) {
        for (String name : names) {
            inputs.put("past_key_values." + name, empty);
        }
    }

    private static void reuseCache(Map<String, OnnxTensor> inputs, String[] names,
            OrtSession.Result result) throws IOException {
        for (String name : names) {
            inputs.put("past_key_values." + name, tensor(result, "present." + name));
        }
    }

    private static OnnxTensor tensor(OrtSession.Result result, String name) throws IOException {
        return (OnnxTensor) result.get(name)
                .orElseThrow(() -> new IOException("The translation model omitted a tensor."));
    }

    @Override
    public synchronized void close() throws OrtException {
        if (!closed) {
            closed = true;
            try {
                decoder.close();
            } catch (OrtException | RuntimeException | Error failure) {
                closeAfterFailure(encoder, failure);
                throw failure;
            }
            encoder.close();
        }
    }

    private static void closeAfterFailure(OrtSession session, Throwable failure) {
        try {
            session.close();
        } catch (OrtException | RuntimeException | Error cleanup) {
            failure.addSuppressed(cleanup);
        }
    }

    private static final class InferenceRun implements AutoCloseable {
        private final OrtSession.RunOptions options = new OrtSession.RunOptions();
        private final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
        private final ScheduledFuture<?> watchdog;
        private final BooleanSupplier cancelled;
        private boolean expired;
        private boolean stopped;
        private boolean closed;

        InferenceRun(BooleanSupplier cancelled) throws OrtException {
            this.cancelled = cancelled;
            watchdog = WATCHDOG.scheduleAtFixedRate(this::poll, 50, 50, TimeUnit.MILLISECONDS);
        }

        private synchronized void poll() {
            if (closed || expired || stopped) {
                return;
            }
            stopped = cancelled.getAsBoolean();
            expired = System.nanoTime() - deadline >= 0;
            if (stopped || expired) {
                try {
                    options.setTerminate(true);
                } catch (OrtException unavailable) {
                    // The next checkpoint still reports the cancellation or timeout.
                }
            }
        }

        synchronized void check() throws IOException {
            poll();
            if (stopped) {
                throw new CancellationException("The translation was cancelled.");
            }
            if (expired) {
                throw new IOException("The translation timed out.");
            }
        }

        @Override
        public synchronized void close() {
            closed = true;
            watchdog.cancel(false);
            options.close();
        }
    }
}
