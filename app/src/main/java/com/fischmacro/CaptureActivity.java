package com.fischmacro;

import android.app.Activity;
import android.content.Intent;
import android.media.projection.MediaProjectionConfig;
import android.media.projection.MediaProjectionManager;
import android.os.Bundle;

/** Invisible screen that only asks for screen capture or sound permission. */
public class CaptureActivity extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (state != null) return;
        if (getIntent().hasExtra("sound")) requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO}, 2);
        else startActivityForResult(getSystemService(MediaProjectionManager.class)
                .createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay()), 1);
    }

    @Override public void onRequestPermissionsResult(int request, String[] names, int[] results) {
        // Allowed after capture began: add the microphone type while this screen is still up.
        if (MacroService.instance != null && MacroService.instance.capturing()) MacroService.instance.foreground();
        finish(); // press Record again once allowed
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        if (result == RESULT_OK && MacroService.instance != null) MacroService.instance.capture(result, data);
        finish();
    }
}
