#!/usr/bin/env bash
set -euo pipefail
: "$ANDROID_HOME" "$1"
out="$1"
sdk="$ANDROID_HOME/build-tools/35.0.0"
jar="$ANDROID_HOME/platforms/android-35/android.jar"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
mkdir -p "$tmp/classes" "$tmp/dex" "$tmp/res"
cat > "$tmp/AndroidManifest.xml" <<'XML'
<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="games.fixture.covers">
  <uses-sdk android:minSdkVersion="29" android:targetSdkVersion="35"/>
  <application android:label="Capas de teste">
    <provider android:name=".CoversProvider" android:authorities="games.fixture.covers.documents"
      android:exported="true" android:grantUriPermissions="true" android:permission="android.permission.MANAGE_DOCUMENTS">
      <intent-filter><action android:name="android.content.action.DOCUMENTS_PROVIDER"/></intent-filter>
    </provider>
  </application>
</manifest>
XML
cat > "$tmp/CoversProvider.java" <<'JAVA'
package games.fixture.covers;

import android.database.Cursor;
import android.database.MatrixCursor;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.os.CancellationSignal;
import android.os.ParcelFileDescriptor;
import android.provider.DocumentsContract.Document;
import android.provider.DocumentsContract.Root;
import android.provider.DocumentsProvider;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;

public final class CoversProvider extends DocumentsProvider {
    private static final String FILE = "Jogoteca-Capa-Teste.png";
    private static final String[] ROOT_COLUMNS = {Root.COLUMN_ROOT_ID, Root.COLUMN_FLAGS,
        Root.COLUMN_TITLE, Root.COLUMN_DOCUMENT_ID, Root.COLUMN_MIME_TYPES};
    private static final String[] DOC_COLUMNS = {Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME,
        Document.COLUMN_MIME_TYPE, Document.COLUMN_FLAGS, Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED};

    @Override public boolean onCreate() { return true; }

    @Override public Cursor queryRoots(String[] projection) {
        MatrixCursor cursor = new MatrixCursor(projection == null ? ROOT_COLUMNS : projection);
        MatrixCursor.RowBuilder row = cursor.newRow();
        for (String name : cursor.getColumnNames()) {
            if (name.equals(Root.COLUMN_ROOT_ID)) row.add("cover-fixtures");
            else if (name.equals(Root.COLUMN_FLAGS)) row.add(Root.FLAG_LOCAL_ONLY);
            else if (name.equals(Root.COLUMN_TITLE)) row.add("Capas de teste");
            else if (name.equals(Root.COLUMN_DOCUMENT_ID)) row.add("root");
            else if (name.equals(Root.COLUMN_MIME_TYPES)) row.add("image/png");
            else row.add(null);
        }
        return cursor;
    }

    private Cursor document(String id, String[] projection) {
        if (!id.equals("root") && !id.equals("cover")) throw new IllegalArgumentException(id);
        boolean dir = id.equals("root");
        MatrixCursor cursor = new MatrixCursor(projection == null ? DOC_COLUMNS : projection);
        MatrixCursor.RowBuilder row = cursor.newRow();
        for (String name : cursor.getColumnNames()) {
            if (name.equals(Document.COLUMN_DOCUMENT_ID)) row.add(id);
            else if (name.equals(Document.COLUMN_DISPLAY_NAME)) row.add(dir ? "Capas de teste" : FILE);
            else if (name.equals(Document.COLUMN_MIME_TYPE)) row.add(dir ? Document.MIME_TYPE_DIR : "image/png");
            else if (name.equals(Document.COLUMN_FLAGS)) row.add(0);
            else if (name.equals(Document.COLUMN_SIZE)) row.add(dir ? null : 4000L);
            else if (name.equals(Document.COLUMN_LAST_MODIFIED)) row.add(System.currentTimeMillis());
            else row.add(null);
        }
        return cursor;
    }

    @Override public Cursor queryDocument(String id, String[] projection) { return document(id, projection); }
    @Override public Cursor queryChildDocuments(String id, String[] projection, String sort) {
        if (!"root".equals(id)) throw new IllegalArgumentException(id);
        return document("cover", projection);
    }

    @Override public ParcelFileDescriptor openDocument(String id, String mode, CancellationSignal signal)
            throws FileNotFoundException {
        if (!"cover".equals(id) || !"r".equals(mode)) throw new FileNotFoundException();
        File file = new File(getContext().getCacheDir(), FILE);
        try {
            Bitmap image = Bitmap.createBitmap(360, 200, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(image);
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            paint.setShader(new LinearGradient(0, 0, 360, 180, 0xff521ac5, 0xfff479bf, Shader.TileMode.CLAMP));
            canvas.drawRect(0, 0, 360, 200, paint);
            paint.setShader(null);
            paint.setColor(0xff190f48);
            canvas.drawCircle(180, 100, 55, paint);
            try (FileOutputStream stream = new FileOutputStream(file)) {
                image.compress(Bitmap.CompressFormat.PNG, 100, stream);
            }
            return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
        } catch (IOException failure) {
            throw new FileNotFoundException(failure.getMessage());
        }
    }
}
JAVA
javac -source 8 -target 8 -cp "$jar" -d "$tmp/classes" "$tmp/CoversProvider.java"
"$sdk/d8" --lib "$jar" --min-api 29 --output "$tmp/dex" "$tmp/classes/games/fixture/covers/CoversProvider.class"
"$sdk/aapt2" link -I "$jar" --manifest "$tmp/AndroidManifest.xml" -o "$tmp/unsigned.apk"
(cd "$tmp/dex" && zip -q -j "$tmp/unsigned.apk" classes.dex)
"$sdk/zipalign" -f 4 "$tmp/unsigned.apk" "$tmp/aligned.apk"
keytool -genkeypair -alias fixture -keystore "$tmp/fixture.p12" -storetype PKCS12 -storepass temporaryfixture -keyalg RSA -validity 2 -dname "CN=Disposable Photos Fixture" >/dev/null 2>&1
"$sdk/apksigner" sign --ks "$tmp/fixture.p12" --ks-pass pass:temporaryfixture --out "$out" "$tmp/aligned.apk"
