package io.github.umairxalii.secondbrain.app;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;

/** Invisible: handles a tap on a widget row. A meeting's call link (https only), a page of the app (sb:route), or ticking a to-do (sbdone:id). */
public class OpenActivity extends Activity {
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Uri u = getIntent().getData();
        String s = u == null || u.getScheme() == null ? "" : u.getScheme();
        try {
            if (s.equals("https")) startActivity(new Intent(Intent.ACTION_VIEW, u).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            else if (s.equals("sb")) startActivity(AgendaWidget.appIntent(this, u.getSchemeSpecificPart()));
            else if (s.equals("sbdone")) Widgets.tick(this, u.getSchemeSpecificPart());
        } catch (Exception ignored) { }
        finish();
    }
}
