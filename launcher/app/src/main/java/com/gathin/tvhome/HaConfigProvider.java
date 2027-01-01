package com.gathin.tvhome;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import java.io.File;
import java.io.FileNotFoundException;
import java.util.List;

/**
 * Lets tools/ha-config.sh write or delete {@code ha-config.json} inside app-private storage.
 * Guarded by {@code WRITE_SECURE_SETTINGS}, which only the ADB shell holds.
 *
 *   content write --uri content://com.gathin.tvhome.ha/config.json < /data/local/tmp/ha-config.json
 *   content delete --uri content://com.gathin.tvhome.ha/config.json
 */
public class HaConfigProvider extends ContentProvider {

    private File target(Uri uri) throws FileNotFoundException {
        List<String> segs = uri.getPathSegments();
        if (segs == null || segs.size() != 1 || !"config.json".equals(segs.get(0)) || getContext() == null) {
            throw new FileNotFoundException(String.valueOf(uri));
        }
        return HaConfig.file(getContext());
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        File f = target(uri);
        if (mode != null && mode.contains("w")) {
            return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_WRITE_ONLY
                    | ParcelFileDescriptor.MODE_CREATE | ParcelFileDescriptor.MODE_TRUNCATE);
        }
        throw new FileNotFoundException("Read not permitted");
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        try {
            return target(uri).delete() ? 1 : 0;
        } catch (FileNotFoundException e) {
            return 0;
        }
    }

    @Override public boolean onCreate() { return true; }
    @Override public String getType(Uri uri) { return null; }
    @Override public Cursor query(Uri uri, String[] p, String s, String[] a, String o) { return null; }
    @Override public Uri insert(Uri uri, ContentValues values) { return null; }
    @Override public int update(Uri uri, ContentValues v, String s, String[] a) { return 0; }
}
