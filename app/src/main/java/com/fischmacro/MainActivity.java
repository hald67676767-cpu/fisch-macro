package com.fischmacro;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.widget.*;

/** The setup screen. */
public class MainActivity extends Activity {
    private TextView state, button;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setGravity(Gravity.CENTER_HORIZONTAL);
        page.setPadding(Ui.dp(this, 24), Ui.dp(this, 32), Ui.dp(this, 24), Ui.dp(this, 32));
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.fish);
        page.addView(logo, new LinearLayout.LayoutParams(Ui.dp(this, 96), Ui.dp(this, 96)));
        page.addView(text("Fisch Macro", 28, 0xFFFFFFFF));
        state = text("", 15, Ui.CYAN);
        page.addView(state);
        button = Ui.chip(this, "Open accessibility settings", Ui.round(this, Ui.GREEN, 18),
                () -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(Ui.dp(this, 280), Ui.dp(this, 52));
        size.topMargin = size.bottomMargin = Ui.dp(this, 16);
        page.addView(button, size);
        String[] steps = {
                "1.  While not on a call, press the button above, then open Accessibility shortcuts.",
                "2.  Tap Accessibility button/gesture (not Quick panel buttons), then Select actions.",
                "3.  Scroll to the bottom, tick Fisch Macro and tap Allow.",
                "No such menu? In Accessibility, open Installed apps and switch Fisch Macro on. If it says restricted: App info  ›  ⋮  ›  Allow restricted settings.",
                "4.  Open Fisch, pick your rod in the menu and put the red circle on open water.",
                "5.  Press Start and share your entire screen. Don't tap Android's round Fisch button: it turns the macro off.",
                "Videos from Record are saved in Movies/FischMacro, without sound."};
        for (int i = 0; i < steps.length; i++) {
            TextView step = text(steps[i], 14, 0xFFDCE8F5);
            step.setGravity(Gravity.START);
            step.setBackground(Ui.round(this, Ui.CHIP, 14));
            step.setPadding(Ui.dp(this, 14), Ui.dp(this, 12), Ui.dp(this, 14), Ui.dp(this, 12));
            LinearLayout.LayoutParams row = new LinearLayout.LayoutParams(Math.min(Ui.dp(this, 480),
                    getResources().getDisplayMetrics().widthPixels - Ui.dp(this, 48)), -2);
            row.topMargin = Ui.dp(this, 8);
            page.addView(step, row);
            step.setAlpha(0);
            step.setTranslationY(Ui.dp(this, 24));
            step.animate().alpha(1).translationY(0).setStartDelay(150 + i * 90L).setDuration(320).start();
        }
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(0xFF0B1B2E);
        scroll.setFillViewport(true);
        scroll.addView(page);
        setContentView(scroll);
        Ui.popIn(logo, 0);
    }

    @Override protected void onResume() {
        super.onResume();
        boolean on = MacroService.instance != null;
        state.setText(on ? "✓ Macro is on. Open Fisch!" : "Macro is off");
        button.setText(on ? "Accessibility settings" : "Turn on in Accessibility");
    }

    private TextView text(String value, int size, int colour) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(colour);
        view.setGravity(Gravity.CENTER);
        return view;
    }
}
