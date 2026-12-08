package com.mohamed.pdf;

import android.app.Application;

import com.tom_roush.pdfbox.android.PDFBoxResourceLoader;

public class PdfApplication extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        try {
            PDFBoxResourceLoader.init(getApplicationContext());
        } catch (Throwable ignored) {
            // PdfBox is only needed for saving; the viewer keeps working without it.
        }
    }
}
