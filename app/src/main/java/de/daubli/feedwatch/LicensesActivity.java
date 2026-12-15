package de.daubli.feedwatch;

import android.graphics.Typeface;
import android.os.Bundle;
import android.util.Log;
import android.util.TypedValue;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.content.res.ResourcesCompat;
import com.google.android.material.appbar.MaterialToolbar;
import de.daubli.feedwatch.ndi.Ndi;
import de.daubli.feedwatch.view.SystemInsets;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Shows the license texts of the third-party code and fonts shipped in the APK, from assets/licenses.
 */
public class LicensesActivity extends AppCompatActivity {

    private static final String TAG = "LicensesActivity";

    /**
     * Heading and asset file of each license, in the order shown.
     */
    private static final String[][] LICENSES = {
            // the NDI SDK asks for its license file with every distribution of its binaries
            {"NDI® SDK", "licenses/ndi.txt"},
            {"Bonjour (mDNSResponder), used by the NDI® SDK", "licenses/bonjour.txt"},
            {"libusb", "licenses/libusb.txt"},
            {"libuvc", "licenses/libuvc.txt"},
            {"libjpeg-turbo", "licenses/libjpeg-turbo.md"},
            {"libyuv", "licenses/libyuv.txt"},
            {"RapidJSON", "licenses/rapidjson.txt"},
            {"UVCAndroid, Oboe, AndroidX and others", "licenses/apache-2.0.txt"},
            {"Public Sans", "licenses/public-sans-OFL.md"},
    };

    /**
     * Shown only when the APK carries the FFmpeg libraries, which are built apart from the app.
     */
    private static final String[] FFMPEG_LICENSE = {"FFmpeg", "licenses/ffmpeg.txt"};

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_licenses);
        SystemInsets.padForSystemBars(findViewById(android.R.id.content));

        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());

        LinearLayout list = findViewById(R.id.licensesList);
        int dp = Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 1,
                getResources().getDisplayMetrics()));
        List<String[]> licenses = new ArrayList<>(Arrays.asList(LICENSES));
        if (Ndi.hasHxDecoders()) {
            licenses.add(2, FFMPEG_LICENSE);
        }
        for (String[] license : licenses) {
            TextView heading = new TextView(this);
            heading.setText(license[0]);
            heading.setTextColor(ContextCompat.getColor(this, R.color.fw_text_primary));
            heading.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
            heading.setTypeface(ResourcesCompat.getFont(this, R.font.public_sans_semibold));
            heading.setPadding(0, list.getChildCount() == 0 ? 0 : 24 * dp, 0, 8 * dp);
            list.addView(heading);

            TextView text = new TextView(this);
            // the NDI file frames its sections with rows of 80 asterisks, which wrap into two ragged rows on a phone
            text.setText(readAsset(license[1]).replaceAll("(?m)^\\*{20,}$", "").replaceAll("\n{3,}", "\n\n").trim());
            text.setTextColor(ContextCompat.getColor(this, R.color.fw_text_secondary));
            text.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            text.setTypeface(Typeface.MONOSPACE);
            text.setBackgroundResource(R.drawable.bg_settings_card);
            text.setPadding(12 * dp, 12 * dp, 12 * dp, 12 * dp);
            list.addView(text);
        }
    }

    private String readAsset(String path) {
        try (InputStream in = getAssets().open(path)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
            return out.toString(StandardCharsets.UTF_8.name());
        } catch (IOException e) {
            Log.e(TAG, "Cannot read " + path, e);
            return path;
        }
    }
}
