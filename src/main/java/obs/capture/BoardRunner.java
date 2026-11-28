package obs.capture;

import obs.model.Board;

public interface BoardRunner extends AutoCloseable {
    CaptureOutcome capture(Board board, RunContext context) throws Exception;

    @Override
    void close();
}
