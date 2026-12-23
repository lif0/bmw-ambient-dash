package io.github.lif0.ambientdash;

import android.service.dreams.DreamService;

public final class ClockDream extends DreamService {
    private ClockFace face;

    @Override
    public void onAttachedToWindow() {
        super.onAttachedToWindow();
        setFullscreen(true);
        setInteractive(true);
        setScreenBright(false);
        face = new ClockFace(this, this::finish);
        setContentView(face);
    }

    @Override
    public void onDetachedFromWindow() {
        if (face != null) {
            face.dispose();
            face = null;
        }
        super.onDetachedFromWindow();
    }
}
