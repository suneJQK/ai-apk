package com.sunejqk.automacro;

import android.app.Application;
import android.content.Context;

/** Giữ Application context để bộ ghi crash dùng được ngoài Activity. */
public final class AppContext {

    private static volatile Context context;

    private AppContext() {
    }

    static void init(Application app) {
        context = app.getApplicationContext();
    }

    public static Context get() {
        return context;
    }
}
