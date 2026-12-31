package com.zuki.browser;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.text.Editable;
import android.text.Spannable;
import android.text.TextWatcher;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;

import androidx.appcompat.widget.AppCompatEditText;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Custom dark-themed code editor with line numbers gutter, regex syntax highlighting
 * (JS, HTML, CSS, JSON), auto-indentation, and basic code formatting.
 */
public class CodeEditorView extends AppCompatEditText {
    public static final String LANG_JS = "JS";
    public static final String LANG_HTML = "HTML";
    public static final String LANG_CSS = "CSS";
    public static final String LANG_JSON = "JSON";

    private static final Pattern JS_KEYWORDS = Pattern.compile(
            "\\b(const|let|var|function|return|async|await|if|else|for|while|do|switch|case|break|continue|try|catch|finally|throw|new|class|extends|import|export|default|true|false|null|undefined|typeof|this|document|window|console|Zuki)\\b");
    private static final Pattern STRINGS = Pattern.compile("(\"(?:\\\\.|[^\"\\\\])*\"|'(?:\\\\.|[^'\\\\])*'|`(?:\\\\.|[^`\\\\])*`)");
    private static final Pattern NUMBERS = Pattern.compile("\\b\\d+(?:\\.\\d+)?\\b");
    private static final Pattern JS_COMMENTS = Pattern.compile("(//[^\\n]*|/\\*[\\s\\S]*?\\*/)");
    private static final Pattern HTML_TAGS = Pattern.compile("(</?[a-zA-Z0-9-]+|\\s*/?>)");
    private static final Pattern HTML_ATTRS = Pattern.compile("\\b([a-zA-Z-:]+)(?=\\s*=)");
    private static final Pattern HTML_COMMENTS = Pattern.compile("(<!--[\\s\\S]*?-->)");
    private static final Pattern CSS_PROPS = Pattern.compile("([a-zA-Z-]+)(?=\\s*:)");
    private static final Pattern CSS_COLORS = Pattern.compile("(#[0-9a-fA-F]{3,8})");

    private final Paint gutterBgPaint = new Paint();
    private final Paint gutterLinePaint = new Paint();
    private final Paint lineNumPaint = new Paint();
    private final int gutterWidthPx;

    private String language = LANG_JS;
    private boolean isHighlighting = false;
    private boolean isAutoIndenting = false;

    private final int colorKeyword;
    private final int colorString;
    private final int colorNumber;
    private final int colorComment;
    private final int colorTag;
    private final int colorAttr;

    public CodeEditorView(Context context) {
        super(context);
        float density = context.getResources().getDisplayMetrics().density;
        gutterWidthPx = Math.round(42 * density);

        colorKeyword = context.getColor(R.color.syntax_keyword);
        colorString = context.getColor(R.color.syntax_string);
        colorNumber = context.getColor(R.color.syntax_number);
        colorComment = context.getColor(R.color.syntax_comment);
        colorTag = context.getColor(R.color.syntax_tag);
        colorAttr = context.getColor(R.color.syntax_attr);

        gutterBgPaint.setColor(context.getColor(R.color.zuki_surface));
        gutterLinePaint.setColor(context.getColor(R.color.zuki_border));
        gutterLinePaint.setStrokeWidth(density);
        lineNumPaint.setColor(context.getColor(R.color.zuki_text_muted));
        lineNumPaint.setTextSize(11 * density);
        lineNumPaint.setTypeface(Typeface.MONOSPACE);
        lineNumPaint.setAntiAlias(true);
        lineNumPaint.setTextAlign(Paint.Align.RIGHT);

        setTypeface(Typeface.MONOSPACE);
        setTextSize(13);
        setTextColor(context.getColor(R.color.zuki_text_primary));
        setBackgroundColor(context.getColor(R.color.zuki_surface_input));
        setGravity(Gravity.TOP | Gravity.START);
        setHorizontallyScrolling(false);
        int pad = Math.round(10 * density);
        setPadding(gutterWidthPx + pad, pad, pad, pad);
        setLineSpacing(4 * density, 1.1f);

        addTextChangedListener(new EditorTextWatcher(this));
    }

    public static final class EditorTextWatcher implements TextWatcher {
        private final CodeEditorView owner;
        private int insertPos = -1;
        private int insertLen = 0;

        public EditorTextWatcher(CodeEditorView owner) {
            this.owner = owner;
        }

        @Override
        public void beforeTextChanged(CharSequence s, int start, int count, int after) {
        }

        @Override
        public void onTextChanged(CharSequence s, int start, int before, int count) {
            insertPos = start;
            insertLen = count;
        }

        @Override
        public void afterTextChanged(Editable s) {
            if (owner.isHighlighting || owner.isAutoIndenting) return;
            if (insertLen == 1 && insertPos >= 0 && insertPos < s.length() && s.charAt(insertPos) == '\n') {
                owner.applyAutoIndent(s, insertPos);
            }
            owner.applyHighlighting(s);
        }
    }

    public void setLanguage(String lang) {
        this.language = lang == null ? LANG_JS : lang;
        if (getText() != null) {
            applyHighlighting(getText());
        }
    }

    public String getLanguage() {
        return language;
    }

    private void applyAutoIndent(Editable s, int newlinePos) {
        int prevStart = newlinePos - 1;
        while (prevStart >= 0 && s.charAt(prevStart) != '\n') prevStart--;
        prevStart++;
        StringBuilder indent = new StringBuilder();
        for (int i = prevStart; i < newlinePos; i++) {
            char ch = s.charAt(i);
            if (ch == ' ' || ch == '\t') indent.append(ch);
            else break;
        }
        if (newlinePos > 0) {
            char before = s.charAt(newlinePos - 1);
            if (before == '{' || before == '[' || before == '(') indent.append("  ");
        }
        if (indent.length() > 0) {
            isAutoIndenting = true;
            s.insert(newlinePos + 1, indent.toString());
            isAutoIndenting = false;
        }
    }

    private void applyHighlighting(Editable editable) {
        if (editable == null || editable.length() > 16000) return;
        isHighlighting = true;
        try {
            ForegroundColorSpan[] old = editable.getSpans(0, editable.length(), ForegroundColorSpan.class);
            for (ForegroundColorSpan sp : old) editable.removeSpan(sp);

            String text = editable.toString();
            switch (language) {
                case LANG_HTML:
                    spanMatches(editable, HTML_TAGS, text, colorTag);
                    spanMatches(editable, HTML_ATTRS, text, colorAttr);
                    spanMatches(editable, STRINGS, text, colorString);
                    spanMatches(editable, HTML_COMMENTS, text, colorComment);
                    break;
                case LANG_CSS:
                    spanMatches(editable, CSS_PROPS, text, colorAttr);
                    spanMatches(editable, CSS_COLORS, text, colorString);
                    spanMatches(editable, NUMBERS, text, colorNumber);
                    spanMatches(editable, STRINGS, text, colorString);
                    spanMatches(editable, JS_COMMENTS, text, colorComment);
                    break;
                case LANG_JSON:
                    spanMatches(editable, STRINGS, text, colorString);
                    spanMatches(editable, NUMBERS, text, colorNumber);
                    spanMatches(editable, Pattern.compile("\\b(true|false|null)\\b"), text, colorKeyword);
                    break;
                case LANG_JS:
                default:
                    spanMatches(editable, JS_KEYWORDS, text, colorKeyword);
                    spanMatches(editable, NUMBERS, text, colorNumber);
                    spanMatches(editable, STRINGS, text, colorString);
                    spanMatches(editable, JS_COMMENTS, text, colorComment);
                    break;
            }
        } finally {
            isHighlighting = false;
        }
    }

    private void spanMatches(Editable editable, Pattern p, String text, int color) {
        Matcher m = p.matcher(text);
        while (m.find()) {
            editable.setSpan(new ForegroundColorSpan(color), m.start(), m.end(),
                    Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int scrollX = getScrollX();
        int height = Math.max(getHeight(), getLineCount() * getLineHeight() + getPaddingTop() + getPaddingBottom());
        canvas.drawRect(scrollX, 0, scrollX + gutterWidthPx, height, gutterBgPaint);
        canvas.drawLine(scrollX + gutterWidthPx, 0, scrollX + gutterWidthPx, height, gutterLinePaint);

        if (getLayout() != null) {
            int count = getLineCount();
            for (int i = 0; i < count; i++) {
                int baseline = getLineBounds(i, null);
                canvas.drawText(String.valueOf(i + 1),
                        scrollX + gutterWidthPx - 10, baseline, lineNumPaint);
            }
        }
        super.onDraw(canvas);
    }

    public static String formatCode(String lang, String raw) {
        if (raw == null) return "";
        if (LANG_JSON.equals(lang)) {
            String t = raw.trim();
            try {
                if (t.startsWith("[")) return new JSONArray(t).toString(2);
                return new JSONObject(t).toString(2);
            } catch (Exception e) {
                return raw;
            }
        }
        // Smart brace/tag indentation formatter for JS / CSS / HTML
        String[] lines = raw.replace("\r\n", "\n").split("\n");
        StringBuilder out = new StringBuilder();
        int indent = 0;
        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.isEmpty()) {
                out.append("\n");
                continue;
            }
            if (trimmed.startsWith("}") || trimmed.startsWith("]") || trimmed.startsWith("</")) {
                indent = Math.max(0, indent - 1);
            }
            for (int i = 0; i < indent; i++) out.append("  ");
            out.append(trimmed).append("\n");
            if (trimmed.endsWith("{") || trimmed.endsWith("[")
                    || (LANG_HTML.equals(lang) && trimmed.startsWith("<") && !trimmed.startsWith("</")
                    && !trimmed.endsWith("/>") && !trimmed.contains("</")
                    && !trimmed.startsWith("<!") && !trimmed.startsWith("<meta") && !trimmed.startsWith("<link")
                    && !trimmed.startsWith("<input") && !trimmed.startsWith("<br") && !trimmed.startsWith("<hr"))) {
                indent++;
            }
        }
        return out.toString().trim();
    }
}
