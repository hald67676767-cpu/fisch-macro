package com.fischmacro;

import android.app.Activity;
import android.content.Intent;
import android.media.projection.MediaProjectionConfig;
import android.media.projection.MediaProjectionManager;
import android.os.Bundle;

/** Invisible screen that only asks for screen capture permission. */
public class CaptureActivity extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (state == null) startActivityForResult(getSystemService(MediaProjectionManager.class)
                .createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay()), 1);
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        if (result == RESULT_OK && MacroService.instance != null) MacroService.instance.capture(result, data);
        finish();
    }
}
