package de.daubli.feedwatch.view.hud;

import java.util.ArrayList;
import java.util.List;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.Space;
import android.widget.TextView;
import androidx.annotation.ColorInt;
import androidx.annotation.DrawableRes;
import androidx.annotation.Nullable;
import com.google.android.material.slider.Slider;
import de.daubli.feedwatch.R;

/**
 * Small popup with the settings of a monitoring tool, opened above its button in the stream HUD. Each section lets
 * the user pick one of a few choices or set a value on a slider, a change applies right away and the popup stays
 * open.
 * <p>
 * On a touch screen the popup does not take focus, so the stream stays in immersive fullscreen. Touches outside of
 * it reach the screen below, which should close it with {@link #dismiss()}. Opened with a TV remote or keyboard it
 * takes the focus instead, so the keys move through its choices, and back closes it.
 */
public class ToolSettingsPopup {

    /**
     * One choice of a section. With an icon or a color it is shown as a tile, the icon or a color dot above the
     * label, otherwise as a text button.
     */
    public static final class Choice {

        final CharSequence label;

        @DrawableRes
        final int icon;

        @Nullable
        @ColorInt
        final Integer swatchColor;

        // factories instead of constructors: an icon and a color are both ints and would be easy to mix up

        public static Choice text(CharSequence label) {
            return new Choice(label, 0, null);
        }

        public static Choice withIcon(CharSequence label, @DrawableRes int icon) {
            return new Choice(label, icon, null);
        }

        public static Choice withColor(CharSequence label, @ColorInt int color) {
            return new Choice(label, 0, color);
        }

        private Choice(CharSequence label, @DrawableRes int icon, @Nullable @ColorInt Integer swatchColor) {
            this.label = label;
            this.icon = icon;
            this.swatchColor = swatchColor;
        }

        boolean isTile() {
            return icon != 0 || swatchColor != null;
        }
    }

    public interface OnChoiceSelectedListener {

        void onChoiceSelected(int index);
    }

    public interface ValueFormatter {

        CharSequence format(int value);
    }

    public interface OnValueChangedListener {

        void onValueChanged(int value);
    }

    private static final float DISABLED_ALPHA = 0.38f;

    private final LayoutInflater inflater;

    private final View content;

    private final ViewGroup sections;

    private final PopupWindow window;

    private int columns = 1;

    @Nullable
    private ViewGroup[] columnViews;

    private int sectionCount;

    // sections added after startRow() go side by side into this row
    @Nullable
    private ViewGroup currentRow;

    private final List<View> sectionViews = new ArrayList<>();

    // the selected choice of the first section, or its slider, where a remote starts
    @Nullable
    private View initialFocus;

    public ToolSettingsPopup(Context context, CharSequence title) {
        inflater = LayoutInflater.from(context);
        content = inflater.inflate(R.layout.popup_tool_settings, null);
        sections = content.findViewById(R.id.toolSettingsSections);
        ((TextView) content.findViewById(R.id.toolSettingsTitle)).setText(title);

        window = new PopupWindow(content, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                false);
        // the content draws its own rounded background
        window.setBackgroundDrawable(new ColorDrawable(0));
        window.setElevation(content.getElevation());
    }

    /**
     * Lays out the sections in the given number of columns, filled row by row, so many sections still fit above the
     * HUD. Call it before adding sections.
     */
    public ToolSettingsPopup setColumns(int columns) {
        this.columns = Math.max(1, columns);
        return this;
    }

    /**
     * Puts the sections added from now on side by side in one row, below what was added before. Use it instead of
     * {@link #setColumns(int)}, e.g. to keep settings that belong together on one line.
     */
    public ToolSettingsPopup startRow() {
        LinearLayout row = new LinearLayout(content.getContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        sections.addView(row, wrappingRowParams());
        currentRow = row;
        return this;
    }

    /**
     * The default parameters would let a row fill the popup's width: the popup, sized to its content, would then
     * leave the row's own width out and come out too narrow for it.
     */
    private static LinearLayout.LayoutParams wrappingRowParams() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    /**
     * @return the number of sections added so far, the index the next one gets
     */
    public int getSectionCount() {
        return sectionViews.size();
    }

    /**
     * Dims a section whose setting has no effect at the moment, its choices can then not be picked. The popup keeps
     * its size.
     */
    public void setSectionEnabled(int index, boolean enabled) {
        View section = sectionViews.get(index);
        section.setAlpha(enabled ? 1f : DISABLED_ALPHA);
        setEnabledDeep(section, enabled);
    }

    private static void setEnabledDeep(View view, boolean enabled) {
        view.setEnabled(enabled);
        if (view.isClickable() || view.getId() == R.id.toolSettingsSlider) {
            // a remote skips what cannot be picked
            view.setFocusable(enabled);
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                setEnabledDeep(group.getChildAt(i), enabled);
            }
        }
    }

    /**
     * Adds a section with the given choices, one of them selected.
     */
    public ToolSettingsPopup addChoices(CharSequence label, List<Choice> choices, int selected,
            OnChoiceSelectedListener listener) {
        View section = inflater.inflate(R.layout.item_tool_settings_section, sections, false);
        ((TextView) section.findViewById(R.id.toolSettingsSectionLabel)).setText(label);
        ViewGroup choiceViews = section.findViewById(R.id.toolSettingsChoices);

        for (int i = 0; i < choices.size(); i++) {
            Choice choice = choices.get(i);
            View choiceView = choice.isTile() ? inflateTile(choice, choiceViews) : inflateTextChoice(choice,
                    choiceViews);

            int index = i;
            choiceView.setActivated(i == selected);
            if (i == selected && initialFocus == null) {
                initialFocus = choiceView;
            }
            choiceView.setOnClickListener(v -> {
                for (int c = 0; c < choiceViews.getChildCount(); c++) {
                    choiceViews.getChildAt(c).setActivated(c == index);
                }
                listener.onChoiceSelected(index);
            });
            choiceViews.addView(choiceView);
        }

        // the last choice needs no gap after it
        View last = choiceViews.getChildAt(choiceViews.getChildCount() - 1);
        if (last != null) {
            ((LinearLayout.LayoutParams) last.getLayoutParams()).setMarginEnd(0);
        }

        addSection(section);
        return this;
    }

    private View inflateTile(Choice choice, ViewGroup parent) {
        View tile = inflater.inflate(R.layout.item_tool_settings_tile, parent, false);
        ((TextView) tile.findViewById(R.id.toolSettingsTileLabel)).setText(choice.label);
        tile.setContentDescription(choice.label);

        if (choice.icon != 0) {
            ImageView icon = tile.findViewById(R.id.toolSettingsTileIcon);
            icon.setImageResource(choice.icon);
            icon.setVisibility(View.VISIBLE);
        } else {
            View swatch = tile.findViewById(R.id.toolSettingsTileSwatch);
            swatch.setBackgroundTintList(ColorStateList.valueOf(choice.swatchColor));
            swatch.setVisibility(View.VISIBLE);
        }
        return tile;
    }

    private View inflateTextChoice(Choice choice, ViewGroup parent) {
        View choiceView = inflater.inflate(R.layout.item_tool_settings_choice, parent, false);
        ((TextView) choiceView.findViewById(R.id.toolSettingsChoiceLabel)).setText(choice.label);
        return choiceView;
    }

    private void addSection(View section) {
        sectionViews.add(section);
        if (currentRow != null) {
            if (currentRow.getChildCount() > 0) {
                // space between the sections of a row
                float density = section.getResources().getDisplayMetrics().density;
                currentRow.addView(new Space(content.getContext()),
                        new LinearLayout.LayoutParams(Math.round(24 * density), 0));
            }
            currentRow.addView(section);
            return;
        }
        if (columns == 1) {
            sections.addView(section);
            return;
        }

        // one vertical container per column, so the sections of a column line up across the rows
        if (columnViews == null) {
            LinearLayout row = new LinearLayout(content.getContext());
            row.setOrientation(LinearLayout.HORIZONTAL);
            sections.addView(row, wrappingRowParams());

            float density = section.getResources().getDisplayMetrics().density;
            columnViews = new ViewGroup[columns];
            for (int i = 0; i < columns; i++) {
                LinearLayout column = new LinearLayout(content.getContext());
                column.setOrientation(LinearLayout.VERTICAL);
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                if (i > 0) {
                    // space between the columns
                    params.setMarginStart(Math.round(24 * density));
                }
                row.addView(column, params);
                columnViews[i] = column;
            }
        }

        columnViews[sectionCount % columns].addView(section);
        sectionCount++;
    }

    /**
     * Adds a section with a slider for whole numbers from {@code from} to {@code to}. The current value is shown next
     * to the label, the ends of the range below the slider. The listener is called while the slider is dragged.
     */
    public ToolSettingsPopup addSlider(CharSequence label, int from, int to, int value, ValueFormatter formatter,
            OnValueChangedListener listener) {
        View section = inflater.inflate(R.layout.item_tool_settings_slider, sections, false);
        ((TextView) section.findViewById(R.id.toolSettingsSliderLabel)).setText(label);
        ((TextView) section.findViewById(R.id.toolSettingsSliderMin)).setText(formatter.format(from));
        ((TextView) section.findViewById(R.id.toolSettingsSliderMax)).setText(formatter.format(to));
        TextView valueView = section.findViewById(R.id.toolSettingsSliderValue);

        int clamped = Math.max(from, Math.min(to, value));
        valueView.setText(formatter.format(clamped));

        Slider slider = section.findViewById(R.id.toolSettingsSlider);
        slider.setValueFrom(from);
        slider.setValueTo(to);
        slider.setStepSize(1);
        slider.setValue(clamped);
        if (initialFocus == null) {
            initialFocus = slider;
        }
        slider.addOnChangeListener((s, newValue, fromUser) -> {
            int rounded = Math.round(newValue);
            valueView.setText(formatter.format(rounded));
            if (fromUser) {
                listener.onValueChanged(rounded);
            }
        });

        addSection(section);
        return this;
    }

    public void setOnDismissListener(@Nullable PopupWindow.OnDismissListener listener) {
        window.setOnDismissListener(listener);
    }

    /**
     * Shows the popup above the anchor, aligned to its left edge and kept inside the window.
     */
    public void showAbove(View anchor) {
        float density = anchor.getResources().getDisplayMetrics().density;
        int gap = Math.round(8 * density);
        int margin = Math.round(8 * density);

        content.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
        int width = content.getMeasuredWidth();
        int height = content.getMeasuredHeight();

        int[] location = new int[2];
        anchor.getLocationInWindow(location);
        int windowWidth = anchor.getRootView().getWidth();

        int x = Math.max(margin, Math.min(location[0], windowWidth - width - margin));
        int y = Math.max(margin, location[1] - height - gap);
        boolean keyNavigation = !anchor.isInTouchMode();
        window.setFocusable(keyNavigation);
        showAt(anchor, x, y);
        if (keyNavigation && initialFocus != null) {
            initialFocus.requestFocus();
        }
    }

    /**
     * Shows the popup below the anchor, right aligned and kept inside the window. For anchors in the top bar.
     */
    public void showBelow(View anchor) {
        float density = anchor.getResources().getDisplayMetrics().density;
        int gap = Math.round(8 * density);
        int margin = Math.round(8 * density);

        content.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
        int width = content.getMeasuredWidth();

        int[] location = new int[2];
        anchor.getLocationInWindow(location);
        int windowWidth = anchor.getRootView().getWidth();

        int alignedRight = location[0] + anchor.getWidth() - width;
        int x = Math.max(margin, Math.min(alignedRight, windowWidth - width - margin));
        int y = location[1] + anchor.getHeight() + gap;
        showAt(anchor, x, y);
    }

    /**
     * Shows the window in the size its content measured. A window that wraps its content is first given the width of
     * a dialog, and wider only when the content cannot fit at all: choices that can wrap their text were squeezed.
     */
    private void showAt(View anchor, int x, int y) {
        window.setWidth(content.getMeasuredWidth());
        window.setHeight(content.getMeasuredHeight());
        window.showAtLocation(anchor, Gravity.TOP | Gravity.START, x, y);
    }

    public boolean isShowing() {
        return window.isShowing();
    }

    public void dismiss() {
        window.dismiss();
    }
}
