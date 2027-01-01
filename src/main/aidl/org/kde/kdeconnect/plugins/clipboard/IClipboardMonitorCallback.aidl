package org.kde.kdeconnect.plugins.clipboard;

import android.os.ParcelFileDescriptor;

interface IClipboardMonitorCallback {
    void onClipboardTextChanged(String text, boolean isSensitive);

    // Images already in the app's clipboard cache do not need a privileged stream.
    void onClipboardFileChanged(in @nullable ParcelFileDescriptor fd, String uri, String mimeType, String displayName, long size, boolean isSensitive);
}
