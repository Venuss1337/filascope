package dev.wiktorfila.filascope.dev;

import dev.wiktorfila.filascope.profiling.Profiler;

/** The profiler API example in docs/ARCHITECTURE.md, compiled so the documentation stays accurate. */
final class DocumentationExamples {
    private DocumentationExamples() {}

    static void profilerApi() {
        var profiler = Profiler.client().orElseThrow();
        var fps = profiler.snapshot().frames().averageFps();      // OptionalDouble

        var buffer = new Profiler.FrameBuffer(2048);              // reuse across frames
        profiler.readHistory(buffer);                             // oldest first, no allocation
        for (int i = 0; i < buffer.size(); i++) {
            long ns = buffer.durationNs(i);
            boolean slow = (buffer.flags(i) & Profiler.FLAG_SLOW) != 0;
        }

        profiler.startCapture();
        // later, on the client thread
        profiler.pauseCapture();
        profiler.readCapture(buffer);                             // includes consecutive frame IDs
        profiler.recordedFrame(buffer.id(buffer.size() - 1)).ifPresent(frame -> frame.sections());
    }
}
