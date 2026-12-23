package tw.colin.shengjing;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.res.ColorStateList;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.widget.EditText;

import tw.colin.shengjing.ui.Ui;

/** Gives system dialogs and text fields the user's main colour (a theme can only hold the default one). */
final class Dialogs {
    private Dialogs() {}

    static AlertDialog tint(AlertDialog d) {
        int[] ids = {DialogInterface.BUTTON_POSITIVE, DialogInterface.BUTTON_NEGATIVE, DialogInterface.BUTTON_NEUTRAL};
        for (int id : ids) if (d.getButton(id) != null) d.getButton(id).setTextColor(Ui.ACCENT_TEXT);
        return d;
    }

    static void tint(EditText e) {
        e.setHighlightColor(Ui.alpha(Ui.ACCENT, 0x55));
        if (e.getBackground() != null) e.setBackgroundTintList(ColorStateList.valueOf(Ui.ACCENT_TEXT));
        if (Build.VERSION.SDK_INT >= 29) {
            Drawable c = e.getTextCursorDrawable();
            if (c != null) {
                c = c.mutate();
                c.setTint(Ui.ACCENT_TEXT);
                e.setTextCursorDrawable(c);
            }
            Drawable h = e.getTextSelectHandle();
            if (h != null) {
                h = h.mutate();
                h.setTint(Ui.ACCENT_TEXT);
                e.setTextSelectHandle(h);
            }
        }
    }
}
