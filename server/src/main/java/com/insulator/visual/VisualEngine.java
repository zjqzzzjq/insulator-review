package com.insulator.visual;

import com.insulator.visual.dto.*;
import java.nio.file.Path;
import java.util.List;

public interface VisualEngine {
    String code();
    List<RawBox> detect(Path imagePath, DetectParams params) throws VisualException;
}

