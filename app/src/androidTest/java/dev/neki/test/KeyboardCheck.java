package dev.neki.test;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.Activity;
import android.app.Instrumentation;
import android.app.UiAutomation;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.graphics.PointF;
import android.graphics.Rect;
import android.inputmethodservice.InputMethodService;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.util.Log;
import android.view.FrameMetrics;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import android.view.inspector.WindowInspector;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import java.util.function.Supplier;

// A framework-only test APK can exercise both builds, including the actual R8
// binary, without depending on symbols removed or renamed by the optimizer.
public final class KeyboardCheck extends Instrumentation {
    private UiAutomation ui;
    private Activity host;
    private String scenario;
    private String profile;
    private String certificate;
    private android.widget.EditText typedInput;

    private void refreshNodes() {
        if (android.os.Build.VERSION.SDK_INT >= 33) ui.clearCache();
        // Reapplying the service configuration clears AccessibilityInteractionClient on API 26–32.
        else ui.setServiceInfo(ui.getServiceInfo());
    }
    private static final String ROW = "фывапролдж";
    private final Map<Integer,Long> changes = new ConcurrentHashMap<>();
    private final List<Long> commits = new ArrayList<>();
    private final List<Long> frames = new ArrayList<>();
    private int late, lostReports;
    private Window keyboardWindow;

    @Override public void onCreate(Bundle arguments) {
        super.onCreate(arguments);
        profile = arguments == null ? "" : arguments.getString("profile","");
        scenario = arguments == null ? "full" : arguments.getString("scenario","full");
        certificate = arguments == null ? "" : arguments.getString("certificate","");
        start();
    }

    @Override public void onStart() {
        super.onStart();
        Bundle result = new Bundle();
        try {
            ui = getUiAutomation();
            boolean reduced = profile.equals("wide") && (scenario.equals("seedPanels") || scenario.equals("panels"));
            // The process-wide ValueAnimator cache isn't synchronised before the first window.
            float durationScale = android.provider.Settings.Global.getFloat(getTargetContext().getContentResolver(),
                android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,1f);
            require((durationScale == 0f) == reduced,"Unexpected animator scale " + durationScale);
            AccessibilityServiceInfo info = ui.getServiceInfo();
            info.eventTypes = AccessibilityEvent.TYPES_ALL_MASK;
            info.notificationTimeout = 0;
            info.flags |= AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS;
            ui.setServiceInfo(info);
            if (!scenario.equals("full") && !scenario.equals("benchmark")) {
                switch (scenario) {
                    case "seedPanels": PanelFixtures.seed(getTargetContext(),profile); break;
                    case "panels": panelGallery(); break;
                    case "motion": studioMotion(); break;
                    case "appdownload": checkAppDownload(); break;
                    case "download": checkDownload(); break;
                    case "offline": checkOfflineTranslation(); break;
                    case "compat": checkCompatibility(); break;
                    case "before": checkUpdate(true); break;
                    case "after": checkUpdate(false); break;
                    default: throw new AssertionError("Unknown scenario " + scenario);
                }
                result.putString("stream","Neki: OK " + scenario + " API " + android.os.Build.VERSION.SDK_INT + "\n");
                finish(Activity.RESULT_OK,result);
                return;
            }
            launch();
            runBurst("balanced");
            settings();
            launch();
            clickText("Скорость");
            clickText("Максимальный");
            SystemClock.sleep(500);
            ui.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK);
            waitFor("home",() -> text("Моя клавиатура"));
            waitFor("active performance mode",() -> text("Максимальный"));
            runBurst("fast");
            if (scenario.equals("benchmark")) {
                result.putString("stream","Neki: OK benchmark\n");
                finish(Activity.RESULT_OK,result);
                return;
            }
            checkLearning();
            checkPunctuation();
            checkGlide();
            checkMemoryPressure();
            checkPrivateChat();
            checkSmartClipboard();
            checkProtectedClipboard();
            openTypedField(android.text.InputType.TYPE_CLASS_TEXT,0);
            tap(boardControl("?123"));
            SystemClock.sleep(450);
            for (String key : new String[]{"2","+","3"}) tap(boardControl(key));
            expectEditor("2+3");
            tap(boardControl("= 5"));
            expectEditor("5");
            openTypedField(android.text.InputType.TYPE_CLASS_TEXT,0,"Итого √144+log(2;8)");
            tap(boardControl("= 15"));
            expectEditor("Итого 15");
            openTypedField(android.text.InputType.TYPE_CLASS_TEXT,0,"Итого, 2+3 рублей.");
            tap(boardControl("= 5"));
            expectEditor("Итого, 5 рублей.");
            checkMacro();
            checkStudio();
            checkSymbols();
            checkBoardModes();
            checkWordTools();
            checkPads();
            checkThemeLibrary();
            launch();
            clickText("Клавиши");
            clickText("По точкам");
            waitFor("control point editor",() -> text("Контур по точкам"));
            clickText("Своя форма");
            waitFor("corner editor",() -> text("Сверху слева"));
            clickText("Повернуть на 90°");
            waitFor("rotated first corner",() -> text("4 %"));
            clickText("По рядам");
            waitFor("linked row",() -> {
                AccessibilityNodeInfo chip = control("По рядам");
                return chip != null && (chip.isChecked() || chip.isSelected()) ? chip : null;
            });
            launch();
            clickText("Оформление");
            clickText("Фон");
            clickText("Сияние");
            waitFor("live background",() -> text("Скорость фона"));
            launch();
            clickText("Оформление");
            clickText("Фон");
            waitFor("saved background",() -> text("Скорость фона"));
            launch();
            clickText("Скорость");
            clickText("Измерить задержку");
            waitFor("latency field",() -> {
                refreshNodes();
                return field();
            });
            openEditor("latency");
            tap(center(waitFor("test letter",() -> find(keyboard(), n -> "ф".equalsIgnoreCase(String.valueOf(n.getText())) || "q".equalsIgnoreCase(String.valueOf(n.getText()))))));
            waitFor("latency reading",() -> text("Букв 1 ·"));
            launch();
            findSetting("украинский","Українська");
            tap(center(waitFor("enable Ukrainian",() -> described("Язык Українська"))));
            waitFor("Ukrainian enabled",() -> {
                AccessibilityNodeInfo box = described("Язык Українська");
                return box != null && box.isChecked() ? box : null;
            });
            launch();
            openEditor("languages");
            boardControl("Русский");
            tap(boardControl("Сменить язык"));
            boardControl("English");
            SystemClock.sleep(450);
            tap(boardControl("Сменить язык"));
            boardControl("Українська");
            SystemClock.sleep(800);
            swipeWord("привіт","Привіт");
            launch();
            openEditor("clipboard");
            runOnMainSync(() -> getTargetContext().getSystemService(android.content.ClipboardManager.class)
                    .setPrimaryClip(android.content.ClipData.newPlainText("Neki","Neki clipboard test")));
            SystemClock.sleep(1800);
            tap(boardControl("Буфер обмена"));
            tap(boardControl("Neki clipboard test"));
            expectEditor("Neki clipboard test");
            checkScreenshot();
            checkLongClipboard();
            checkShortcut();
            checkLandscape();
            result.putString("stream","Neki: OK, settings and live preview verified\n");
            finish(Activity.RESULT_OK,result);
        } catch (Throwable error) {
            result.putString("stream",Log.getStackTraceString(error));
            finish(Activity.RESULT_CANCELED,result);
        }
    }

    private void checkAppDownload() {
        launch();
        findSetting("ml kit","Google ML Kit");
        clickText("Языковые пакеты");
        waitFor("model dialog",() -> text("Пакеты ML Kit"));
        // The dialog is visible while the initial ML Kit inventory still
        // disables the switch. Wait for the ready state, then read a fresh node.
        waitFor("Toggle Wi-Fi only after model refresh",() -> {
            if (described("Скачать ru") == null) return null;
            AccessibilityNodeInfo toggle = described("Только Wi-Fi");
            if (toggle == null || !toggle.isEnabled() || !toggle.isClickable()) return null;
            require(toggle.isChecked(),"Expected Wi-Fi only");
            return toggle.performAction(AccessibilityNodeInfo.ACTION_CLICK) ? toggle : null;
        });
        waitFor("unrestricted",() -> text("Neki разрешает мобильную сеть. Ограничения Android сохраняются."));
        tap(center(waitFor("Russian download",() -> described("Скачать ru"))));
        for (int i=0;i<180;i++) {
            if (described("Удалить ru") != null) return;
            SystemClock.sleep(1000);
        }
        throw new AssertionError("Download from MainActivity timed out");
    }

    private void checkDownload() throws Exception {
        symbolScenario = true;
        openTypedField(android.text.InputType.TYPE_CLASS_TEXT,0);
        tool("Переводчик");
        saveFrame("after-tools",false);
        boardControl("Google ML Kit (офлайн)");
        boardControl("Пакеты");
        picture("missing");
        panelTap("Пакеты");
        boardControl("Скачать ru");
        picture("packages");
        panelTap("Скачать ru");
        picture("downloading");
        for (int i=0;i<180;i++) {
            refreshNodes();
            AccessibilityNodeInfo installed = find(keyboard(),n -> "Удалить ru".equals(n.getContentDescription()));
            if (installed != null) {
                picture("installed");
                return;
            }
            if (find(keyboard(),n -> String.valueOf(n.getText()).contains("ML Kit недоступен")) != null) break;
            SystemClock.sleep(1000);
        }
        picture("failed");
        boardControl("Удалить ru");
    }

    private void checkOfflineTranslation() throws Exception {
        symbolScenario = true;
        for (String source : new String[]{"Привет","Hello"}) {
            boolean english = source.equals("Hello");
            String selected = english ? source : source + "👩🏽‍💻";
            openTypedField(android.text.InputType.TYPE_CLASS_TEXT,0,selected);
            runOnMainSync(() -> typedInput.selectAll());
            tool("Переводчик");
            if (!english) {
                panelTap("Google ML Kit (офлайн)");
                boardControl("Система");
                panelTap("DeepL");
                boardControl("Отправка в DeepL только по нажатию");
                panelTap("DeepL");
                panelTap("Google ML Kit (офлайн)");
            }
            if (english) motionTap("direction",boardControl("Сменить направление"));
            panelTap("Из выделения");
            boardControl(selected);
            if (english) motionTap("result",boardControl("Перевести с Google"));
            else {
                panelTap("Редактировать оригинал");
                tap(boardControl("Удалить"));
                boardControl(source);
                expectEditor(selected);
            }
            boardControl("Powered by Google Translate");
            boardControl("Вставить перевод");
            if (!english) {
                picture("translation-input");
                panelTap("Назад к панели");
                boardControl(source);
            }
            picture(english ? "en-ru" : "ru-en");
            panelTap("Копировать");
            String copied = waitFor("translated clipboard",() -> {
                android.content.ClipData clip = host.getSystemService(android.content.ClipboardManager.class).getPrimaryClip();
                if (clip == null || clip.getDescription().getExtras() == null ||
                    !clip.getDescription().getExtras().getBoolean("android.content.extra.IS_SENSITIVE")) return null;
                String value = String.valueOf(clip.getItemAt(0).getText());
                return value.matches(english ? "(?s).*[а-яА-Я].*" : "(?s).*[a-zA-Z].*") ? value : null;
            });
            expectEditor(selected);
            panelTap("Вставить перевод");
            expectEditor(copied);
        }
        StringBuilder phrase = new StringBuilder();
        for (int n=0; n<18; n++) phrase.append("A long line in the editor.\n");
        openTypedField(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE,0,phrase.toString());
        runOnMainSync(() -> typedInput.selectAll());
        tool("Переводчик");
        panelTap("Из выделения");
        panelTap("Пакеты");
        panelTap("К переводчику");
        panelTap("Копировать оригинал");
        waitFor("untruncated original",() -> {
            android.content.ClipData clip = host.getSystemService(android.content.ClipboardManager.class).getPrimaryClip();
            return clip != null && phrase.toString().contentEquals(clip.getItemAt(0).getText()) ? clip : null;
        });
        picture("long-original");
        panelTap("Перевести с Google");
        boardControl("Powered by Google Translate");
        picture("long-translation");
        panelTap("Действия перевода");
        picture("translation-actions");
        panelTap("О машинном переводе");
        boardControl("К переводчику");
        panelTap("К переводчику");
        expectEditor(phrase.toString());
        panelTap("Пакеты");
        panelTap("Удалить ru");
        panelTap("Удалить пакет");
        boardControl("Скачать ru");
        picture("deleted");
        panelTap("К переводчику");
        boardControl("Пакеты");
        openTypedField(android.text.InputType.TYPE_CLASS_TEXT,
            android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        tool("Переводчик");
        boardControl("В защищённом поле и инкогнито перевод отключён");
    }

    private void checkCompatibility() {
        openTypedField(android.text.InputType.TYPE_CLASS_TEXT,0);
        AccessibilityNodeInfo firstLanguage = waitFor("default space bar",() -> {
            refreshNodes();
            return find(keyboard(),n -> "Русский".equals(String.valueOf(n.getText())) || "English".equals(String.valueOf(n.getText())));
        });
        require("Русский".equals(String.valueOf(firstLanguage.getText())),"Unexpected initial layout " + firstLanguage.getText());
        tap(boardControl("ф"));
        tap(boardControl("а"));
        expectEditor("Фа");
        tap(boardControl("Сменить язык"));
        boardControl("English");
        SystemClock.sleep(450);
        tap(boardControl("a"));
        expectEditor("Фаa");
        tap(boardControl("Удалить"));
        expectEditor("Фа");
        padEditor(android.text.InputType.TYPE_CLASS_NUMBER | android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
        for (String key : new String[]{"1",".","5"}) tap(boardControl(key));
        expectEditor("1.5");
        padEditor(android.text.InputType.TYPE_CLASS_NUMBER | android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        boardControl("Удалить");
        boardControl("0");
        require(find(keyboard(),n -> "*#".equals(n.getText()) || "ABC".equals(n.getText())) == null,
                "PIN field exposes symbol pages");
        checkProtectedClipboard();
        checkLongClipboard();
    }

    private void setClipboard(String value) {
        runOnMainSync(() -> getTargetContext().getSystemService(android.content.ClipboardManager.class)
                .setPrimaryClip(android.content.ClipData.newPlainText("Neki",value)));
    }

    private void checkSmartClipboard() {
        openTypedField(android.text.InputType.TYPE_CLASS_TEXT,0);
        String message = "Код подтверждения Neki: 031-829";
        setClipboard(message);
        tap(boardControl("Вставить код"));
        expectEditor("031829");
        String link = "https://example.org/neki-test";
        String note = "Neki ordinary note";
        setClipboard(link);
        waitFor("link stored",() -> hasRoomClip(link) ? Boolean.TRUE : null);
        setClipboard(note);
        waitFor("note stored",() -> hasRoomClip(note) ? Boolean.TRUE : null);
        setClipboard(link);
        SystemClock.sleep(1500);
        require(hasRoomClip(note,java.util.Arrays.asList(message,"031829")),"Missing control");
        java.io.File file = getTargetContext().getDatabasePath("history.db");
        try (android.database.sqlite.SQLiteDatabase db = android.database.sqlite.SQLiteDatabase.openDatabase(
                file.getPath(),null,android.database.sqlite.SQLiteDatabase.OPEN_READONLY);
                android.database.Cursor rows = db.rawQuery("SELECT count(*),max(Clip.created) FROM Clip " +
                "JOIN Part ON Clip.id=Part.owner WHERE CAST(Part.bytes AS TEXT)=?",new String[]{link})) {
            require(rows.moveToFirst() && rows.getInt(0) == 1,"Non-adjacent clipboard duplicate");
            require(rows.getLong(1) == android.database.DatabaseUtils.longForQuery(db,
                    "SELECT max(created) FROM Clip",null),"Repeated text did not move to the top");
        }
        tap(boardControl("Буфер обмена"));
        boardControl(note);
        tap(boardControl("Ссылки"));
        boardControl(link);
        refreshNodes();
        require(find(keyboard(),n -> note.equals(String.valueOf(n.getText()))) == null,"Note in link category");
        tap(boardControl(link));
        expectEditor("031829" + link);
    }

    private void checkProtectedClipboard() {
        int text = android.text.InputType.TYPE_CLASS_TEXT;
        openTypedField(text,0);
        setClipboard("Ваш код входа 091563");
        SystemClock.sleep(500);
        setClipboard("007421");
        SystemClock.sleep(500);
        setClipboard("Neki public control");
        SystemClock.sleep(1400);
        openTypedField(text,android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        setClipboard("Neki private example");
        SystemClock.sleep(1400);
        openTypedField(text,0);
        openTypedField(text | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD,0);
        setClipboard("Neki password example");
        SystemClock.sleep(1400);
        // Reopen a normal field before overwriting each clip. The keyboard must
        // not import a protected item still present in Android's clipboard.
        openTypedField(text,0);
        openTypedField(text | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,0);
        setClipboard("Neki silent example");
        SystemClock.sleep(1400);
        openTypedField(text,0);
        SystemClock.sleep(1000);
        runOnMainSync(() -> {
            android.content.ClipData clip = android.content.ClipData.newPlainText("test","Neki sensitive example");
            android.os.PersistableBundle flags = new android.os.PersistableBundle();
            flags.putBoolean("android.content.extra.IS_SENSITIVE",true);
            clip.getDescription().setExtras(flags);
            getTargetContext().getSystemService(android.content.ClipboardManager.class).setPrimaryClip(clip);
        });
        SystemClock.sleep(1500);
        tap(boardControl("Буфер обмена"));
        boardControl("Neki public control");
        refreshNodes();
        List<String> protectedItems = java.util.Arrays.asList("Neki private example","Neki sensitive example",
                "Neki password example","Neki silent example","Ваш код входа 091563","007421");
        require(find(keyboard(),n -> protectedItems.contains(String.valueOf(n.getText()))) == null,
                "Unexpected protected clipboard item");
        // A hidden or offscreen row is still a privacy failure.
        waitFor("public Room control",() -> hasRoomClip("Neki public control",protectedItems) ? Boolean.TRUE : null);
        Bundle data = new Bundle();
        data.putString("stream","Neki: private field and sensitive clipboard isolation verified\n");
        sendStatus(0,data);
    }

    private boolean hasRoomClip(String expected) {
        return hasRoomClip(expected,Collections.emptyList());
    }

    private boolean hasRoomClip(String expected, List<String> forbidden) {
        java.io.File file = getTargetContext().getDatabasePath("history.db");
        if (!file.isFile()) return false;
        try (android.database.sqlite.SQLiteDatabase database = android.database.sqlite.SQLiteDatabase.openDatabase(
                file.getPath(),null,android.database.sqlite.SQLiteDatabase.OPEN_READONLY)) {
            // Opening the file and committing Room's schema are separate steps on first use.
            if (database.getVersion() == 0) return false;
            if (!containsClip(database,expected)) return false;
            for (String blocked : forbidden) {
                require(!containsClip(database,blocked),"Protected clipboard item was written to Room");
            }
            return true;
        } catch (android.database.sqlite.SQLiteDatabaseLockedException busy) {
            return false;
        }
    }

    private static boolean containsClip(android.database.sqlite.SQLiteDatabase database, String value) {
        try (android.database.Cursor cursor = database.rawQuery(
                "SELECT Clip.id FROM Clip JOIN Part ON Clip.id=Part.owner " +
                "WHERE Part.position=0 AND CAST(Part.bytes AS TEXT)=?",new String[]{value})) {
            return cursor.moveToFirst();
        }
    }

    private void checkUpdate(boolean before) {
        String text = "Neki 2.0.18 · сохранить ★";
        String replacement = "Neki replacement clip";
        if (before) {
            createMacro("Thanks","ty","Thank you",false);
            setAutoCaps(false);
        } else {
            // Check the persisted control before changing anything in the new version.
            launch();
            findSetting("регистр","Заглавные в начале предложения");
            waitFor("restored lowercase preference",() -> {
                AccessibilityNodeInfo toggle = control("Заглавные в начале предложения");
                return toggle != null && toggle.isCheckable() && !toggle.isChecked() ? toggle : null;
            });
            waitFor("both Room entries after upgrade",() ->
                    hasRoomClip(text) && hasRoomClip(replacement) ? Boolean.TRUE : null);
        }
        launch();
        openEditor("upgraded IME");
        String ime = android.provider.Settings.Secure.getString(getTargetContext().getContentResolver(),
                android.provider.Settings.Secure.DEFAULT_INPUT_METHOD);
        require(ime != null && ime.startsWith("dev.neki/"),"Unexpected input method " + ime);
        if (before) {
            setClipboard(text);
            waitFor("previous Room row",() -> hasRoomClip(text) ? Boolean.TRUE : null);
            // Ensure the original entry can't be recreated from the system clipboard.
            setClipboard(replacement);
            waitFor("replacement Room row",() -> hasRoomClip(replacement) ? Boolean.TRUE : null);
            tap(boardControl("Сменить язык"));
            boardControl("English");
            SystemClock.sleep(800);
        } else {
            boardControl("English");
            tap(boardControl("Буфер обмена"));
            tap(boardControl(text));
            expectEditor(text);
            openTypedField(android.text.InputType.TYPE_CLASS_TEXT,0);
            tap(boardControl("t"));
            tap(boardControl("y"));
            expectEditor("ty");
            tap(boardControl("ty · Thanks"));
            expectEditor("Thank you");
            tap(boardControl("Удалить"));
            expectEditor("ty");
            tap(boardControl("English"));
            tap(boardControl("t"));
            tap(boardControl("y"));
            expectEditor("ty ty");
            tap(boardControl("ty · Thanks"));
            expectEditor("ty Thank you");
            tap(boardControl("Удалить"));
            expectEditor("ty ty");
        }
    }

    private void checkLongClipboard() {
        // Recent Android versions impose a 5000-unit filter on single-line EditText.
        openTypedField(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE,0);
        StringBuilder body = new StringBuilder("Neki long text ");
        while (body.length() < 31999) body.append('я');
        body.append("🦊");
        while (body.length() < 63998) body.append('X');
        body.append("🌱\nПоследняя строка");
        String expected = body.toString();
        setClipboard(expected);
        SystemClock.sleep(1600);
        tap(boardControl("Буфер обмена"));
        tap(center(waitFor("long clip",() -> {
            refreshNodes();
            return find(keyboard(),n -> n.getText() != null && n.getText().toString().startsWith("Neki long text "));
        })));
        // Accessibility truncates long values. Read the test editor on its own UI thread.
        int[] length = {0};
        for (int attempt = 0; attempt < 120; attempt++) {
            runOnMainSync(() -> length[0] = typedInput.length());
            if (length[0] >= expected.length()) break;
            SystemClock.sleep(100);
        }
        require(length[0] == expected.length(),"Pasted " + length[0] + " of " + expected.length() + " UTF-16 units");
        boolean[] matches = {false};
        runOnMainSync(() -> matches[0] = expected.contentEquals(typedInput.getText()));
        require(matches[0],"Boundary emoji or text changed during paste");
        Bundle data = new Bundle();
        data.putString("stream","Neki: full clipboard paste verified, " + expected.length() + " UTF-16 units\n");
        sendStatus(0,data);
    }

    private void createMacro(String name, String command, String body, boolean auto) {
        launch();
        findSetting("макросы","Создать макрос");
        clickText("Создать макрос");
        waitFor("macro dialog",() -> text("Текст шаблона"));
        String[] values = {name,command,body};
        for (int index = 0; index < values.length; index++) {
            int which = index;
            Bundle args = new Bundle();
            args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,values[index]);
            waitFor("macro field " + index,() -> {
                refreshNodes();
                int[] counter = {0};
                AccessibilityNodeInfo input = find(ui.getRootInActiveWindow(),n ->
                        "android.widget.EditText".equals(n.getClassName()) && counter[0]++ == which);
                return input != null && input.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT,args) ? input : null;
            });
            SystemClock.sleep(300);
        }
        if (auto) {
            for (int i = 0; i < 5 && control("Раскрывать по пробелу") == null; i++) {
                refreshNodes();
                AccessibilityNodeInfo list = find(ui.getRootInActiveWindow(),n -> n.isScrollable() &&
                        (n.getActions() & AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) != 0);
                if (list != null) list.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD);
                SystemClock.sleep(450);
            }
            clickText("Раскрывать по пробелу");
            waitFor("macro auto enabled",() -> {
                AccessibilityNodeInfo toggle = control("Раскрывать по пробелу");
                return toggle != null && toggle.isChecked() ? toggle : null;
            });
        }
        clickText("Сохранить");
        SystemClock.sleep(800);
    }

    private void checkMacro() {
        createMacro("Test","/x","«{cursor}»",false);
        createMacro("Reply","brb","Be right back",true);
        openTypedField(android.text.InputType.TYPE_CLASS_TEXT,0);
        tap(boardControl("?123"));
        SystemClock.sleep(450);
        tap(boardControl("/"));
        tap(boardControl("ABC"));
        SystemClock.sleep(450);
        tap(boardControl("x"));
        expectEditor("/x");
        tap(boardControl("/x · Test"));
        expectEditor("«»");
        waitFor("macro cursor",() -> {
            refreshNodes();
            AccessibilityNodeInfo node = field();
            return node != null && node.getTextSelectionStart() == 1 && node.getTextSelectionEnd() == 1 ? node : null;
        });
        tap(boardControl("Удалить"));
        expectEditor("/x");

        int text = android.text.InputType.TYPE_CLASS_TEXT;
        openTypedField(text,0);
        for (String letter : new String[]{"b","r","b"}) tap(boardControl(letter));
        expectEditor("Brb");
        boardControl("brb · Reply");
        tap(boardControl("English"));
        expectEditor("Be right back");
        tap(boardControl("Удалить"));
        expectEditor("Brb");
        tap(boardControl("English"));
        expectEditor("Brb ");
        openTypedField(text,0,"site/brb");
        tap(boardControl("English"));
        expectEditor("site/brb ");
        openTypedField(text,0,"brb");
        tap(boardControl("brb · Reply"));
        expectEditor("Be right back");
        tap(boardControl("x"));
        tap(boardControl("Удалить"));
        expectEditor("Be right back");
        openTypedField(text | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,0,"brb");
        tap(boardControl("English"));
        expectEditor("brb ");

        openTypedField(android.text.InputType.TYPE_CLASS_TEXT,0);
        tap(boardControl("Инструменты"));
        SystemClock.sleep(400);
        tap(boardControl("Шаблоны"));
        SystemClock.sleep(400);
        tap(boardControl("Test"));
        expectEditor("«»");
        tap(boardControl("Инструменты"));
        SystemClock.sleep(400);
        tap(boardControl("Темы"));
        SystemClock.sleep(400);
        // QuickThemes is lazy and newest first. Older themes can be off screen.
        boardControl("Пульсар");
        for (int page = 0; page < 8; page++) {
            refreshNodes();
            if (find(keyboard(), n -> "Сепия".equals(String.valueOf(n.getText()))) != null) break;
            AccessibilityNodeInfo list = find(keyboard(), n -> n.isScrollable() &&
                    (n.getActions() & AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) != 0);
            if (list == null || !list.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) break;
            SystemClock.sleep(550);
        }
        boardControl("Сепия");
        tap(boardControl("К инструментам"));
        SystemClock.sleep(450);
        tap(boardControl("К буквам"));
        Bundle data = new Bundle();
        data.putString("stream","Neki: inline calculator, slash and bare macros, cursor and undo verified\n");
        sendStatus(0,data);
    }

    private void checkShortcut() {
        ui.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK);
        SystemClock.sleep(450);
        launch();
        findSetting("свайп вверх глобус","Свайп вверх · Глобус");
        clickText("Глобус");
        clickText("Правка текста");
        SystemClock.sleep(550);
        openTypedField(android.text.InputType.TYPE_CLASS_TEXT,0,"hello world");
        PointF start = boardControl("Сменить язык");
        PointF end = new PointF(start.x,start.y-48*getTargetContext().getResources().getDisplayMetrics().density);
        long down = SystemClock.uptimeMillis();
        inject(down,MotionEvent.ACTION_DOWN,start);
        SystemClock.sleep(70);
        inject(down,MotionEvent.ACTION_MOVE,end);
        SystemClock.sleep(60);
        inject(down,MotionEvent.ACTION_UP,end);
        boardControl("‹ слово");
        SystemClock.sleep(400);
        tap(boardControl("Выделять"));
        SystemClock.sleep(400);
        tap(boardControl("‹ слово"));
        waitFor("select one word",() -> {
            refreshNodes();
            AccessibilityNodeInfo editor = field();
            return editor != null && Math.abs(editor.getTextSelectionEnd()-editor.getTextSelectionStart()) == 5
                    ? editor : null;
        });
        expectEditor("hello world");
        tap(boardControl("К буквам"));
        Bundle data = new Bundle();
        data.putString("stream","Neki: configurable upward gesture and word selection verified\n");
        sendStatus(0,data);
    }

    private void checkLandscape() {
        ui.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK);
        SystemClock.sleep(550);
        require(ui.setRotation(UiAutomation.ROTATION_FREEZE_90),"Could not rotate emulator");
        try {
            waitFor("landscape",() -> {
                android.util.DisplayMetrics metrics = getTargetContext().getResources().getDisplayMetrics();
                return metrics.widthPixels > metrics.heightPixels ? metrics : null;
            });
            SystemClock.sleep(1000);
            openTypedField(android.text.InputType.TYPE_CLASS_TEXT,0);
            tap(boardControl("Режим одной руки"));
            tap(boardControl("Разделить клавиатуру"));
            boardControl("Соединить клавиатуру");
            SystemClock.sleep(550);
            String language = waitFor("split language",() -> {
                refreshNodes();
                for (String label : new String[]{"English","Русский","Українська"})
                    if (find(keyboard(),n -> label.contentEquals(String.valueOf(n.getText()))) != null) return label;
                return null;
            });
            String word = language.equals("English") ? "hello" : language.equals("Русский") ? "привет" : "привіт";
            swipeWord(word,Character.toUpperCase(word.charAt(0)) + word.substring(1));
            tap(boardControl("Удалить"));
            waitFor("remove split swipe",() -> {
                refreshNodes();
                AccessibilityNodeInfo editor = field();
                return editor != null && android.text.TextUtils.isEmpty(editor.getText()) ? editor : null;
            });
            tap(boardControl("Соединить клавиатуру"));
            boardControl("Режим одной руки");
            Bundle data = new Bundle();
            data.putString("stream","Neki: landscape split swipe and return to full width verified\n");
            sendStatus(0,data);
        } finally {
            ui.setRotation(UiAutomation.ROTATION_UNFREEZE);
        }
    }

    private void checkScreenshot() throws Exception {
        ui.grantRuntimePermission(getTargetContext().getPackageName(),android.Manifest.permission.READ_MEDIA_IMAGES);
        launch();
        String label = "Снимки экрана в клавиатуре";
        findSetting("скриншоты",label);
        clickText(label);
        waitFor("screenshot option",() -> {
            AccessibilityNodeInfo toggle = control(label);
            return toggle != null && toggle.isChecked() ? toggle : null;
        });
        launch();
        openEditor("screenshot");
        android.content.ContentResolver resolver = getTargetContext().getContentResolver();
        android.content.ContentValues values = new android.content.ContentValues();
        values.put("_display_name","Screenshot_neki_test.png");
        values.put("relative_path","Pictures/Screenshots/");
        values.put("mime_type","image/png");
        values.put("is_pending",1);
        android.net.Uri uri = resolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI,values);
        try {
            try (java.io.OutputStream out = resolver.openOutputStream(uri)) {
                android.graphics.Bitmap bitmap = android.graphics.Bitmap.createBitmap(100,200,android.graphics.Bitmap.Config.ARGB_8888);
                bitmap.eraseColor(android.graphics.Color.GREEN);
                bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,out);
                bitmap.recycle();
            }
            values.clear();
            values.put("is_pending",0);
            resolver.update(uri,values,null,null);
            boardControl("Снимок экрана");
            SystemClock.sleep(1500);
            tap(boardControl("Буфер обмена"));
            boardControl("Снимок экрана");
        } finally {
            resolver.delete(uri,null,null);
        }
    }

    private void launch() {
        Activity home = startActivitySync(new Intent().setClassName(getTargetContext(),"dev.neki.MainActivity")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
        host = home;
        waitFor("focused settings window",() -> home.hasWindowFocus() ? home : null);
        waitFor("home controls",() -> text("Моя клавиатура"));
    }

    private static void require(boolean condition, String error) {
        if (!condition) throw new AssertionError(error);
    }

    private static <T> T waitFor(String title, Supplier<T> lookup) {
        for (int i = 0; i < 60; i++) {
            T value = lookup.get();
            if (value != null) return value;
            SystemClock.sleep(100);
        }
        throw new AssertionError("Timed out waiting for " + title);
    }

    private AccessibilityNodeInfo find(AccessibilityNodeInfo node, Predicate<AccessibilityNodeInfo> test) {
        if (node == null || test.test(node)) return node;
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo found = find(node.getChild(i),test);
            if (found != null) return found;
        }
        return null;
    }

    private AccessibilityNodeInfo field() {
        return find(ui.getRootInActiveWindow(), n -> "android.widget.EditText".equals(n.getClassName()));
    }

    private AccessibilityNodeInfo text(String label) {
        // Read a new semantics tree after a Compose state change. Some Android
        // images do not send a content-changed event to an automation service.
        refreshNodes();
        return find(ui.getRootInActiveWindow(), n -> n.getText() != null &&
                n.getText().toString().contains(label));
    }

    private AccessibilityNodeInfo keyboard() {
        for (AccessibilityWindowInfo win : ui.getWindows()) {
            if (win.getType() == AccessibilityWindowInfo.TYPE_INPUT_METHOD) return win.getRoot();
        }
        return null;
    }

    private static PointF center(AccessibilityNodeInfo node) {
        Rect rect = new Rect();
        node.getBoundsInScreen(rect);
        require(!rect.isEmpty(), "Empty bounds for " + node.getText());
        return new PointF(rect.exactCenterX(),rect.exactCenterY());
    }

    private List<PointF> keyPositions() {
        List<PointF> result = new ArrayList<>();
        for (int i = 0; i < ROW.length(); i++) {
            String letter = ROW.substring(i,i+1);
            result.add(center(waitFor("key " + letter, () -> find(keyboard(),
                    n -> n.getText() != null && letter.equalsIgnoreCase(n.getText().toString())))));
        }
        for (PointF p : result) {
            require(Math.abs(p.y-result.get(0).y) <= 3f, "Misaligned letters " + result);
        }
        return result;
    }

    private void inject(long down, int action, PointF... points) {
        injectAt(down,SystemClock.uptimeMillis(),action,points);
    }

    private void injectAt(long down, long eventTime, int action, PointF... points) {
        injectAt(down,eventTime,action,false,points);
    }

    private void injectAt(long down, long eventTime, int action, boolean sync, PointF... points) {
        MotionEvent.PointerProperties[] props = new MotionEvent.PointerProperties[points.length];
        MotionEvent.PointerCoords[] coords = new MotionEvent.PointerCoords[points.length];
        for (int i = 0; i < points.length; i++) {
            props[i] = new MotionEvent.PointerProperties();
            props[i].id = i;
            props[i].toolType = MotionEvent.TOOL_TYPE_FINGER;
            coords[i] = new MotionEvent.PointerCoords();
            coords[i].x = points[i].x;
            coords[i].y = points[i].y;
            coords[i].pressure = 1;
            coords[i].size = .1f;
        }
        MotionEvent event = MotionEvent.obtain(down,eventTime,action,points.length,
                props,coords,0,0,1,1,0,0,InputDevice.SOURCE_TOUCHSCREEN,0);
        try {
            require(ui.injectInputEvent(event,sync),"Touch rejected");
        } finally {
            event.recycle();
        }
    }

    private void tap(PointF point) {
        long down = SystemClock.uptimeMillis();
        inject(down,MotionEvent.ACTION_DOWN,point);
        SystemClock.sleep(35);
        inject(down,MotionEvent.ACTION_UP,point);
    }

    private void pair(PointF first, PointF second) {
        long down = SystemClock.uptimeMillis();
        int pointer = 1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT;
        commits.add(down);
        // Model the same physical tap lengths even when the emulator pauses the test thread.
        // Latency samples above/below use actual send times.
        injectAt(down,down,MotionEvent.ACTION_DOWN,first);
        SystemClock.sleep(40);
        commits.add(SystemClock.uptimeMillis());
        injectAt(down,down+40,MotionEvent.ACTION_POINTER_DOWN | pointer,first,second);
        SystemClock.sleep(18);
        // Lift the second thumb first. Ordering by release would reverse every pair.
        injectAt(down,down+58,MotionEvent.ACTION_POINTER_UP | pointer,first,second);
        SystemClock.sleep(12);
        injectAt(down,down+70,MotionEvent.ACTION_UP,first);
        SystemClock.sleep(25);
    }

    private InputMethodService imeService(View view) {
        Context ctx = view.getContext();
        for (int depth = 0; depth < 16 && ctx instanceof ContextWrapper; depth++) {
            if (ctx instanceof InputMethodService) return (InputMethodService)ctx;
            ctx = ((ContextWrapper)ctx).getBaseContext();
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup)view;
            for (int i = 0; i < group.getChildCount(); i++) {
                InputMethodService found = imeService(group.getChildAt(i));
                if (found != null) return found;
            }
        }
        return null;
    }

    private Window imeWindow(View root) {
        InputMethodService service = imeService(root);
        return service == null ? null : service.getWindow().getWindow();
    }

    @SuppressWarnings("deprecation")
    private void checkMemoryPressure() {
        // Start with a known cursor and text regardless of the previous gesture test.
        openTypedField(android.text.InputType.TYPE_CLASS_TEXT,0,"Привет ");
        boardControl("English");
        InputMethodService[] ime = new InputMethodService[1];
        runOnMainSync(() -> {
            for (View root : WindowInspector.getGlobalWindowViews()) {
                ime[0] = imeService(root);
                if (ime[0] != null) break;
            }
        });
        require(ime[0] != null,"Missing IME before memory test");
        runOnMainSync(() -> ime[0].onTrimMemory(android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW));
        swipeWord("hello","Привет hello");
        ui.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK);
        waitFor("hidden IME before trim",() -> {
            refreshNodes();
            return keyboard() == null ? Boolean.TRUE : null;
        });
        runOnMainSync(() -> ime[0].onTrimMemory(android.content.ComponentCallbacks2.TRIM_MEMORY_BACKGROUND));
        openTypedField(android.text.InputType.TYPE_CLASS_TEXT,0);
        boardControl("English");
        for (String key : new String[]{"h","e","l"}) tap(boardControl(key));
        expectEditor("Hel");
        tap(boardControl("Hello"));
        expectEditor("Hello ");
        swipeWord("hello","Hello hello");
        Bundle data = new Bundle();
        data.putString("stream","Neki: active and hidden IME recovered from memory pressure\n");
        sendStatus(0,data);
    }

    private void openEditor(String mode) {
        // Android reconnects the active IME when instrumentation restarts
        // the target process. Do not use a cached pre-restart window list.
        for (int attempt = 0; attempt < 4; attempt++) {
            refreshNodes();
            AccessibilityNodeInfo editor = waitFor("test editor", this::field);
            if (editor.isFocused() && keyboard() != null) break;
            tap(center(editor));
            for (int i = 0; i < 20; i++) {
                SystemClock.sleep(120);
                refreshNodes();
                if (keyboard() != null) break;
            }
            if (keyboard() != null) break;
        }
        waitFor(mode + " IME window",() -> {
            refreshNodes();
            return keyboard();
        });
        SystemClock.sleep(700);
    }

    private AccessibilityNodeInfo described(String label) {
        refreshNodes();
        return find(ui.getRootInActiveWindow(),n -> label.equals(n.getContentDescription()));
    }

    private PointF boardControl(String title) {
        try {
            return center(waitFor(title, () -> {
                refreshNodes();
                return find(keyboard(), n -> title.equals(n.getContentDescription()) ||
                        title.equalsIgnoreCase(String.valueOf(n.getText())));
            }));
        } catch (AssertionError missing) {
            if (symbolScenario) {
                StringBuilder nodes = new StringBuilder();
                find(keyboard(),n -> {
                    if (n.getContentDescription() != null) nodes.append(" [").append(n.getContentDescription()).append("]");
                    if (n.getText() != null) nodes.append(" ").append(n.getText());
                    return false;
                });
                throw new AssertionError(missing.getMessage() + ", symbol panel nodes " + nodes);
            }
            throw missing;
        }
    }

    private boolean symbolScenario;

    private void checkSymbols() {
        symbolScenario = true;
        launch();
        openEditor("symbols");
        tap(boardControl("Символы"));
        tap(boardControl("Стрелки"));
        tap(boardControl("←"));
        expectEditor("←");
        tap(boardControl("Двойные"));
        boardControl("⇔");
        tap(boardControl("Поиск Unicode"));
        boardControl("English");
        SystemClock.sleep(350);
        for (String letter : new String[]{"s","t","a","r"}) tap(boardControl(letter));
        boardControl("Нет совпадений. Измените запрос или фильтр.");
        expectEditor("←");
        panelTap("Закрыть поиск");
        boardControl("⇔");
        panelTap("К категориям");
        panelTap("Поиск Unicode");
        for (String letter : new String[]{"s","t","a","r"}) tap(boardControl(letter));
        // Input injection is asynchronous. Match the last key in the query
        // before requesting the target coordinates from the result grid.
        boardControl("star");
        tap(boardControl("★"));
        expectEditor("←★");
        boardControl("English");
        panelTap("Закрыть поиск");
        tap(boardControl("Все блоки Unicode"));
        tap(boardControl("Basic Latin"));
        boardControl("Только доступные в шрифте");
        tap(boardControl("К списку блоков"));
        boardControl("Basic Latin");
        tap(boardControl("К категориям"));
        boardControl("Все блоки Unicode");
        tap(boardControl("Назад к вводу"));
        tap(boardControl("Эмодзи"));
        tap(boardControl("😀"));
        expectEditor("←★😀");
        tap(boardControl("Поиск эмодзи"));
        boardControl("English");
        SystemClock.sleep(350);
        for (String letter : new String[]{"t","e","c","h"}) tap(boardControl(letter));
        tap(boardControl("👩‍💻"));
        expectEditor("←★😀👩‍💻");
        tap(boardControl("Очистить поиск"));
        for (String letter : new String[]{"t","h","u","m","b"}) tap(boardControl(letter));
        PointF thumb = boardControl("👍");
        long down = SystemClock.uptimeMillis();
        inject(down,MotionEvent.ACTION_DOWN,thumb);
        SystemClock.sleep(850);
        inject(down,MotionEvent.ACTION_UP,thumb);
        tap(boardControl("Вставить 👍🏽"));
        expectEditor("←★😀👩‍💻👍🏽");
        // The shorter window is re-anchored at the bottom after closing
        // search. Wait for the feed and its toolbar before sampling coordinates.
        panelTap("Закрыть поиск");
        boardControl("Сетка эмодзи");
        panelTap("Мои");
        boardControl("Каомодзи");
        tap(boardControl("К категориям"));
        PointF category = boardControl("Люди");
        long jumpStart = SystemClock.uptimeMillis();
        tap(category);
        boardControl("Люди и жесты");
        boardControl("Категории эмодзи · Люди");
        long jumpTime = SystemClock.uptimeMillis()-jumpStart;
        AccessibilityNodeInfo grid = waitFor("emoji scrolling",() -> {
            refreshNodes();
            return find(keyboard(),n -> "Сетка эмодзи".equals(n.getContentDescription()) && n.isScrollable());
        });
        Rect bounds = new Rect();
        grid.getBoundsInScreen(bounds);
        PointF finger = new PointF(bounds.centerX(),bounds.top + bounds.height()*.22f);
        long scrollStart = SystemClock.uptimeMillis();
        inject(scrollStart,MotionEvent.ACTION_DOWN,finger);
        for (int step=1; step<=10; step++) {
            SystemClock.sleep(25);
            finger.y = bounds.top + bounds.height()*(.22f+.06f*step);
            inject(scrollStart,MotionEvent.ACTION_MOVE,finger);
        }
        SystemClock.sleep(150);
        inject(scrollStart,MotionEvent.ACTION_UP,finger);
        // A fling can move the header completely off screen. Verify the section
        // and its visible cells rather than a specific final pixel offset.
        SystemClock.sleep(550);
        refreshNodes();
        AccessibilityNodeInfo root = keyboard();
        if (find(root,n -> "Категории эмодзи · Лица".equals(n.getContentDescription())) == null) {
            AccessibilityNodeInfo current = find(root,n -> "Сетка эмодзи".equals(n.getContentDescription()));
            require(current != null && current.performAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD),
                    "Cannot scroll back across people boundary, grid " + bounds);
        }
        boardControl("Категории эмодзи · Лица");
        waitFor("visible face section emoji",() -> {
            refreshNodes();
            return find(keyboard(),n -> n.getText() != null && n.getText().length() >= 2 &&
                    "💤💭🗯️🗨️👁️‍🗨️💬🕳️💨💦💫💥💢💯❤️‍🩹❤️‍🔥🖤🤍🤎💜💙💚💛🧡❤💘😍🤩😘😀".contains(n.getText()));
        });
        Bundle timing = new Bundle();
        timing.putString("stream","Neki: emoji category and scroll verified including UI automation, jump "
                + jumpTime + "ms, scroll " + (SystemClock.uptimeMillis()-scrollStart) + "ms\n");
        sendStatus(0,timing);
        tap(boardControl("Лица"));
        boardControl("Лица и эмоции");
        tap(boardControl("Назад к вводу"));
        symbolScenario = false;
        float full = boardControl("Символы").x;
        tap(boardControl("Режим одной руки"));
        PointF moveLeft = boardControl("Переместить влево");
        require(boardControl("Символы").x > full + 10,"Board did not move right");
        tap(moveLeft);
        boardControl("Переместить вправо");
        require(boardControl("Символы").x < full - 10,"Board did not move left");
        tap(boardControl("На всю ширину"));
        boardControl("Режим одной руки");
        require(Math.abs(boardControl("Символы").x - full) < 3,"Full width lost");
        SystemClock.sleep(400);
        tap(boardControl("Инструменты"));
        tap(boardControl("Шрифты"));
        tap(boardControl("𝐀𝐛𝐜 𝟏𝟐𝟑"));
        boardControl("Обычный");
        SystemClock.sleep(400);
        tap(boardControl("q"));
        waitFor("only styled Q after emoji", () -> {
            refreshNodes();
            AccessibilityNodeInfo editor = field();
            if (editor == null) return null;
            String actual = String.valueOf(editor.getText());
            return ("←★😀👩‍💻👍🏽𝐪".equals(actual) || "←★😀👩‍💻👍🏽𝐐".equals(actual)) ? editor : null;
        });
        tap(boardControl("Обычный"));
        boardControl("Сменить язык");
        Bundle data = new Bundle();
        tap(boardControl("?123"));
        boardControl("ABC");
        SystemClock.sleep(350);
        tap(boardControl("_"));
        tap(boardControl("=\\<"));
        boardControl("%");
        SystemClock.sleep(350);
        tap(boardControl("["));
        tap(boardControl("]"));
        waitFor("both symbol pages", () -> {
            refreshNodes();
            AccessibilityNodeInfo editor = field();
            return editor != null && String.valueOf(editor.getText()).endsWith("_[]") ? editor : null;
        });
        tap(boardControl("ABC"));
        boardControl("?123");
        data.putString("stream","Neki: one-handed layout and decorative typing verified. Unicode and emoji inserted into editor\n");
        sendStatus(0,data);
    }

    private void padEditor(int type) {
        openTypedField(type,0);
    }

    private void openTypedField(int type, int options) {
        openTypedField(type,options,"");
    }

    private void openTypedField(int type, int options, String initial) {
        openTypedField(type,options,initial,false);
    }

    @android.annotation.TargetApi(31)
    private android.widget.EditText legacyCursorField() {
        return new android.widget.EditText(host) {
            @Override public android.view.inputmethod.InputConnection onCreateInputConnection(
                    android.view.inputmethod.EditorInfo info) {
                android.view.inputmethod.InputConnection base = super.onCreateInputConnection(info);
                if (base == null) return null;
                return new android.view.inputmethod.InputConnectionWrapper(base,false) {
                    @Override public android.view.inputmethod.SurroundingText getSurroundingText(
                            int before, int after, int flags) {
                        return null;
                    }
                };
            }
        };
    }

    private void openTypedField(int type, int options, String initial, boolean legacy) {
        launch();
        runOnMainSync(() -> {
            android.widget.EditText input = legacy && android.os.Build.VERSION.SDK_INT >= 31
                    ? legacyCursorField() : new android.widget.EditText(host);
            typedInput = input;
            input.setInputType(type);
            input.setText(initial);
            input.setSelection(initial.length());
            input.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE | options);
            host.setContentView(input,new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,300));
            input.requestFocus();
            input.post(() -> host.getSystemService(android.view.inputmethod.InputMethodManager.class)
                    .showSoftInput(input,0));
        });
        openEditor("field " + type + "/" + options);
    }

    private void checkPrivateChat() {
        int text = android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE;
        int local = android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING;
        int silent = android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS;
        openTypedField(text,local);
        swipeWord("hello","Hello");
        tap(boardControl(","));
        expectEditor("Hello, ");
        swipeWord("hello","Hello, hello");
        tap(boardControl("Удалить"));
        expectEditor("Hello, ");
        openTypedField(text | silent,local);
        swipeWord("hello","Hello");
        swipeWord("hello","Hello hello");
        tap(boardControl("Удалить"));
        expectEditor("Hello ");
        tap(boardControl(","));
        expectEditor("Hello, ");
        Bundle data = new Bundle();
        data.putString("stream","Neki: private chat swipe, spacing and undo verified\n");
        sendStatus(0,data);
    }

    private void checkPads() {
        launch();
        openEditor("manual pad");
        tap(boardControl("Инструменты"));
        SystemClock.sleep(400);
        tap(boardControl("Цифровая"));
        SystemClock.sleep(400);
        tap(boardControl("1"));
        tap(boardControl("*#"));
        tap(boardControl("Пауза"));
        tap(boardControl("Ждать"));
        tap(boardControl("123"));
        tap(boardControl("2"));
        expectEditor("1,;2");
        padEditor(android.text.InputType.TYPE_CLASS_PHONE);
        tap(boardControl("+"));
        tap(boardControl("7"));
        tap(boardControl("*#"));
        tap(boardControl("#"));
        expectEditor("+7#");
        padEditor(android.text.InputType.TYPE_CLASS_NUMBER | android.text.InputType.TYPE_NUMBER_FLAG_SIGNED |
                android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
        tap(boardControl("-"));
        tap(boardControl("3"));
        tap(boardControl("."));
        tap(boardControl("5"));
        expectEditor("-3.5");
        padEditor(android.text.InputType.TYPE_CLASS_NUMBER | android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        boardControl("0");
        boardControl("Удалить");
        refreshNodes();
        require(find(keyboard(),n -> "*#".equals(n.getText()) || "ABC".equals(n.getText())) == null,
                "PIN field exposes symbol pages");
        Bundle status = new Bundle();
        status.putString("stream","Neki: manual, phone, decimal and PIN pads verified\n");
        sendStatus(0,status);
    }

    private void checkWordTools() {
        String prefix = "Тут ";
        String value = prefix + "кто-нибудь";
        openTypedField(android.text.InputType.TYPE_CLASS_TEXT,0,value);
        tap(boardControl("Инструменты"));
        tap(boardControl("Правка текста"));
        tap(boardControl("‹ слово"));
        waitFor("compound start",() -> {
            refreshNodes();
            AccessibilityNodeInfo node = field();
            return node != null && node.getTextSelectionStart() == prefix.length()
                    && node.getTextSelectionEnd() == prefix.length() ? node : null;
        });
        tap(boardControl("Слово"));
        waitFor("compound selection",() -> {
            refreshNodes();
            AccessibilityNodeInfo node = field();
            return node != null && node.getTextSelectionStart() == prefix.length()
                    && node.getTextSelectionEnd() == value.length() ? node : null;
        });
        runOnMainSync(() -> {
            android.text.SpannableString span = new android.text.SpannableString("я");
            span.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD),0,1,
                    android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            getTargetContext().getSystemService(android.content.ClipboardManager.class)
                    .setPrimaryClip(android.content.ClipData.newPlainText("Neki",span));
        });
        tap(boardControl("Без стиля"));
        expectEditor(prefix + "я");
        tap(boardControl("Строка"));
        waitFor("whole line selected",() -> {
            refreshNodes();
            AccessibilityNodeInfo node = field();
            return node != null && node.getTextSelectionStart() == 0
                    && node.getTextSelectionEnd() == prefix.length()+1 ? node : null;
        });
        runOnMainSync(() -> require(typedInput.getText().getSpans(0,typedInput.length(),
                android.text.style.StyleSpan.class).length == 0,"Style retained after plain paste"));
        tap(boardControl("К инструментам"));
        SystemClock.sleep(450);
        tap(boardControl("К буквам"));
    }

    private void checkBoardModes() {
        launch();
        openEditor("tool grid");
        tap(boardControl("q"));
        tap(boardControl("w"));
        SystemClock.sleep(650);
        tap(boardControl("Инструменты"));
        SystemClock.sleep(400);
        tap(boardControl("Правка текста"));
        SystemClock.sleep(400);
        tap(boardControl("Выбрать всё"));
        waitFor("selection in editor",() -> {
            refreshNodes();
            AccessibilityNodeInfo node = field();
            return node != null && Math.abs(node.getTextSelectionEnd()-node.getTextSelectionStart()) == 2 ? node : null;
        });
        tap(boardControl("К инструментам"));
        SystemClock.sleep(450);
        tap(boardControl("К буквам"));
        SystemClock.sleep(400);
        tap(boardControl("Инструменты"));
        SystemClock.sleep(400);
        String original = String.valueOf(field().getText());
        tap(boardControl("Переводчик"));
        SystemClock.sleep(500);
        tap(boardControl("Из выделения"));
        boardControl("qw");
        tap(boardControl("qw"));
        SystemClock.sleep(500);
        tap(boardControl("e"));
        tap(boardControl("Готово"));
        boardControl("qwe");
        expectEditor(original);
        tap(boardControl("К инструментам"));
        SystemClock.sleep(500);
        tap(boardControl("Плавающая клавиатура"));
        PointF handle = boardControl("Переместить клавиатуру");
        SystemClock.sleep(600);
        handle = boardControl("Переместить клавиатуру");
        long down = SystemClock.uptimeMillis();
        inject(down,MotionEvent.ACTION_DOWN,handle);
        for (int i = 1; i <= 6; i++) {
            SystemClock.sleep(50);
            inject(down,MotionEvent.ACTION_MOVE,new PointF(handle.x,handle.y-32*i));
        }
        inject(down,MotionEvent.ACTION_UP,new PointF(handle.x,handle.y-192));
        SystemClock.sleep(700);
        require(boardControl("Переместить клавиатуру").y < handle.y-40,"Keyboard did not move");
        tap(boardControl("Закрепить клавиатуру"));
        waitFor("keyboard docked",() -> {
            refreshNodes();
            AccessibilityNodeInfo root = keyboard();
            return root != null && find(root,n -> "Закрепить клавиатуру".equals(n.getContentDescription())) == null ? root : null;
        });
        boardControl("Сменить язык");
    }

    private void checkStudio() {
        ui.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK);
        SystemClock.sleep(600);
        launch();
        findSetting("порядок кнопок","Порядок кнопок");
        waitFor("toolbar editor",() -> text("Исходный порядок"));
        SystemClock.sleep(350);
        PointF first = center(waitFor("first visible tool",() -> described("Буфер обмена вправо")));
        tap(first);
        waitFor("toolbar item moved",() -> {
            AccessibilityNodeInfo node = described("Буфер обмена вправо");
            return node != null && center(node).y > first.y ? node : null;
        });
        clickText("Исходный порядок");
        waitFor("toolbar reset",() -> {
            AccessibilityNodeInfo node = described("Буфер обмена вправо");
            return node != null && Math.abs(center(node).y - first.y) < 3 ? node : null;
        });
        Bundle data = new Bundle();
        data.putString("stream","Neki: settings search and toolbar reorder verified\n");
        sendStatus(0,data);
    }

    private void findSetting(String query, String title) {
        searchSettings(query);
        clickText(title);
        waitFor("search dismissed",() -> text("Поиск настроек") == null ? Boolean.TRUE : null);
        SystemClock.sleep(750);
    }

    private void searchSettings(String query) {
        tap(center(waitFor("search settings",() -> described("Поиск настроек"))));
        Bundle args = new Bundle();
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,query);
        waitFor("editable search dialog",() -> {
            // The home screen also contains an EditText while the dialog opens.
            refreshNodes();
            AccessibilityNodeInfo root = ui.getRootInActiveWindow();
            if (find(root,n -> "Поиск настроек".equals(
                    String.valueOf(n.getText()))) == null) return null;
            AccessibilityNodeInfo input = find(root,n -> "android.widget.EditText".equals(n.getClassName()) && n.isVisibleToUser());
            return input != null && input.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT,args)
                    ? input : null;
        });
        waitFor("search query " + query,() -> text(query));
    }

    private void openLearningSettings() {
        launch();
        findSetting("обучение","Запоминать набранные слова");
        waitFor("local learning",() -> text("Локальное обучение"));
    }

    private void checkLearning() {
        openLearningSettings();
        String toggle = "Запоминать набранные слова";
        clickText(toggle);
        waitFor("learning enabled",() -> {
            AccessibilityNodeInfo node = control(toggle);
            return node != null && node.isChecked() ? node : null;
        });
        launch();
        openEditor("learning");
        for (int repeat = 0; repeat < 2; repeat++) {
            for (String letter : new String[]{"ф","ы","ж","ф"}) tap(boardControl(letter));
            tap(boardControl("Русский"));
        }
        waitFor("typed words",() -> {
            refreshNodes();
            AccessibilityNodeInfo editor = field();
            return editor != null && "Фыжф фыжф ".equals(String.valueOf(editor.getText())) ? editor : null;
        });
        launch();
        openEditor("learned suggestion");
        for (String letter : new String[]{"ф","ы","ж"}) tap(boardControl(letter));
        boardControl("Фыжф");
        int textType = android.text.InputType.TYPE_CLASS_TEXT;
        for (int repeat = 0; repeat < 2; repeat++) {
            openTypedField(textType,0);
            for (String key : new String[]{"я","Русский","н","а","Русский","ф","ы","ж"}) tap(boardControl(key));
            tap(boardControl("фыжф"));
            expectEditor("Я на фыжф ");
        }
        openTypedField(textType,0,"Я на ");
        boardControl("фыжф");
        for (int repeat = 0; repeat < 2; repeat++) {
            openTypedField(textType,0);
            for (String key : new String[]{"н","к","Русский"}) tap(boardControl(key));
            expectEditor("Ну ");
            tap(boardControl("Удалить"));
            expectEditor("Нк");
        }
        openTypedField(textType,0);
        for (String key : new String[]{"н","к","Русский"}) tap(boardControl(key));
        expectEditor("Нк ");
        openTypedField(textType,android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        for (String key : new String[]{"н","к","Русский"}) tap(boardControl(key));
        expectEditor("Ну ");
        for (int repeat = 0; repeat < 2; repeat++) {
            openTypedField(textType,0);
            for (String key : new String[]{"п","р","и","в","т","е"}) tap(boardControl(key));
            tap(boardControl("Привет"));
            expectEditor("Привет ");
        }
        openLearningSettings();
        waitFor("two learned words",() -> text("Выучено слов: 2"));
        waitFor("typed correction",() -> text("При наборе: 1"));
        waitFor("learned phrase and rejection",() -> text("Фраз: 1 · Исключений: 1"));
        clickText("Очистить выученное");
        AccessibilityNodeInfo confirm = waitFor("clear dialog button",() -> {
            refreshNodes();
            AccessibilityNodeInfo node = find(ui.getRootInActiveWindow(),
                    n -> "Очистить".equals(String.valueOf(n.getText())));
            while (node != null && !node.isClickable()) node = node.getParent();
            return node;
        });
        require(confirm.performAction(AccessibilityNodeInfo.ACTION_CLICK),"Clear was not confirmed");
        waitFor("no learned words",() -> text("Выучено слов: 0"));
        waitFor("cleared typed corrections",() -> text("При наборе: 0"));
        waitFor("cleared personalization",() -> text("Фраз: 0 · Исключений: 0"));
        clickText(toggle);
        Bundle data = new Bundle();
        data.putString("stream","Neki: local learning, suggestion and clearing verified\n");
        sendStatus(0,data);
    }

    private void expectEditor(String expected) {
        String actual = "";
        for (int attempt = 0; attempt < 40; attempt++) {
            refreshNodes();
            AccessibilityNodeInfo editor = field();
            if (editor != null) actual = String.valueOf(editor.getText());
            if (expected.equals(actual)) return;
            SystemClock.sleep(100);
        }
        throw new AssertionError("Expected [" + expected + "], got [" + actual + "]");
    }

    private void setAutoCaps(boolean enabled) {
        launch();
        String title = "Заглавные в начале предложения";
        findSetting("регистр",title);
        clickText(title);
        waitFor("auto caps " + enabled,() -> {
            AccessibilityNodeInfo toggle = control(title);
            return toggle != null && toggle.isCheckable() && toggle.isChecked() == enabled ? toggle : null;
        });
    }

    private void slideTap(PointF start, PointF end) {
        long down = SystemClock.uptimeMillis();
        injectAt(down,down,MotionEvent.ACTION_DOWN,start);
        SystemClock.sleep(32);
        injectAt(down,down+32,MotionEvent.ACTION_MOVE,end);
        injectAt(down,down+58,MotionEvent.ACTION_UP,end);
    }

    private void checkEdges() {
        openTypedField(android.text.InputType.TYPE_CLASS_TEXT,0);
        PointF a = boardControl("ф"), b = boardControl("ы");
        float step = b.x-a.x;
        slideTap(new PointF(a.x+.44f*step,a.y),new PointF(a.x+.71f*step,a.y));
        expectEditor("ы");
        PointF left = boardControl("я"), right = boardControl("ю");
        step = boardControl("ч").x-left.x;
        slideTap(new PointF(left.x-.56f*step,left.y),new PointF(left.x-.31f*step,left.y));
        expectEditor("ыя");
        slideTap(new PointF(right.x+.56f*step,right.y),new PointF(right.x+.31f*step,right.y));
        expectEditor("ыяю");
        PointF space = boardControl("Русский"), delete = boardControl("Удалить");
        float x = boardControl("и").x, height = space.y-delete.y;
        slideTap(new PointF(x,space.y-.42f*height),new PointF(x,space.y-.68f*height));
        expectEditor("ыяюи");
        tap(delete);
        tap(space);
        expectEditor("ыяю ");
        slideTap(new PointF(a.x+.47f*(b.x-a.x),a.y-.12f*height),
                new PointF(a.x+.61f*(b.x-a.x),a.y+.14f*height));
        expectEditor("ыяю ф");
        Bundle data = new Bundle();
        data.putString("stream","Neki: overlapping Shift and letter, Shift, delete, space edges verified\n");
        sendStatus(0,data);
    }

    private void checkPunctuation() {
        setAutoCaps(false);
        openTypedField(android.text.InputType.TYPE_CLASS_TEXT,0);
        PointF d = boardControl("д"), z = boardControl("ж");
        long down = SystemClock.uptimeMillis() - 700;
        int second = 1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT;
        injectAt(down,down,MotionEvent.ACTION_DOWN,d);
        SystemClock.sleep(100);
        injectAt(down,down+40,MotionEvent.ACTION_POINTER_DOWN | second,d,z);
        injectAt(down,down+58,MotionEvent.ACTION_POINTER_UP | second,d,z);
        injectAt(down,down+70,MotionEvent.ACTION_UP,d);
        expectEditor("дж");
        pair(boardControl("Удалить"),boardControl("ф"));
        expectEditor("дф");
        pair(boardControl("Заглавные"),boardControl("ф"));
        expectEditor("дфФ");
        tap(boardControl("ф"));
        expectEditor("дфФф");
        pair(boardControl(","),boardControl("ф"));
        expectEditor("дфФф, ф");
        pair(boardControl("а"),boardControl("а"));
        expectEditor("дфФф, фаа");
        checkEdges();
        openTypedField(android.text.InputType.TYPE_CLASS_TEXT,0);
        PointF held = boardControl("д");
        long hold = SystemClock.uptimeMillis();
        inject(hold,MotionEvent.ACTION_DOWN,held);
        SystemClock.sleep(850);
        inject(hold,MotionEvent.ACTION_UP,held);
        expectEditor(";");
        launch();
        openEditor("lowercase");
        tap(boardControl("ф"));
        tap(boardControl(","));
        expectEditor("ф, ");
        for (String key : new String[]{"Русский","ы",".","Русский","а"}) tap(boardControl(key));
        expectEditor("ф, ы. а");
        tap(boardControl("Сменить язык"));
        for (String key : new String[]{".","English","q",",","w"}) tap(boardControl(key));
        expectEditor("ф, ы. а. q, w");
        tap(boardControl("Заглавные"));
        boardControl("Заглавные включены");
        tap(center(waitFor("uppercase E key",() -> {
            refreshNodes();
            return find(keyboard(),n -> "E".equals(String.valueOf(n.getText())));
        })));
        expectEditor("ф, ы. а. q, wE");
        boardControl("Заглавные");
        tap(boardControl("r"));
        expectEditor("ф, ы. а. q, wEr");
        tap(boardControl("Сменить язык"));
        boardControl("Русский");
        setAutoCaps(true);
        waitFor("correction enabled by default",() -> {
            AccessibilityNodeInfo toggle = control("Автоисправление");
            return toggle != null && toggle.isChecked() ? toggle : null;
        });
        openTypedField(android.text.InputType.TYPE_CLASS_TEXT,0);
        for (String key : new String[]{"п","р","и","с","т","у","п","а","й","Русский"}) tap(boardControl(key));
        expectEditor("Приступай ");
        openTypedField(android.text.InputType.TYPE_CLASS_TEXT,0,"Я думаю что");
        tap(boardControl("думаю, что"));
        expectEditor("Я думаю, что ");
        tap(boardControl("Удалить"));
        expectEditor("Я думаю что");
        openTypedField(android.text.InputType.TYPE_CLASS_TEXT,0,"Нужно учится");
        tap(boardControl("Нужно учиться"));
        expectEditor("Нужно учиться ");
        tap(boardControl("Удалить"));
        expectEditor("Нужно учится");
        openTypedField(android.text.InputType.TYPE_CLASS_TEXT,0,"Они не бояться");
        tap(boardControl("не боятся"));
        expectEditor("Они не боятся ");
        tap(boardControl("Удалить"));
        expectEditor("Они не бояться");
        openTypedField(android.text.InputType.TYPE_CLASS_TEXT,0,"Буду через 21 минут");
        tap(boardControl("21 минуту"));
        expectEditor("Буду через 21 минуту ");
        tap(boardControl("Удалить"));
        expectEditor("Буду через 21 минут");
        openTypedField(android.text.InputType.TYPE_CLASS_TEXT,0,"Через 12 ");
        tap(boardControl("минут"));
        expectEditor("Через 12 минут ");
        openTypedField(android.text.InputType.TYPE_CLASS_TEXT,0,"Я иду на ");
        boardControl("работу");
        openTypedField(android.text.InputType.TYPE_CLASS_TEXT,0,"Я был на ");
        boardControl("работе");
        openTypedField(android.text.InputType.TYPE_CLASS_TEXT,0,"Из за");
        tap(boardControl("Из-за"));
        expectEditor("Из-за ");
        openTypedField(android.text.InputType.TYPE_CLASS_TEXT,0,"Спасибо что");
        boardControl("Спасибо, что");
        tap(boardControl("Русский"));
        expectEditor("Спасибо что ");
        openTypedField(android.text.InputType.TYPE_CLASS_TEXT,0,"Спс за ");
        boardControl("помощь");
        openTypedField(android.text.InputType.TYPE_CLASS_TEXT,0,"Сенкс");
        boardControl("Спасибо");
        tap(boardControl("Русский"));
        expectEditor("Сенкс ");
        openTypedField(android.text.InputType.TYPE_CLASS_TEXT,0,"норммм");
        tap(boardControl("нормально"));
        expectEditor("нормально ");
        openTypedField(android.text.InputType.TYPE_CLASS_TEXT,0,"Привееет");
        boardControl("Привет");
        tap(boardControl("Русский"));
        expectEditor("Привееет ");
        boardControl("как");
        openTypedField(android.text.InputType.TYPE_CLASS_TEXT,0,"Кто то");
        tap(boardControl("Русский"));
        expectEditor("Кто-то ");
        tap(boardControl("Удалить"));
        expectEditor("Кто то");
        tap(boardControl("Русский"));
        expectEditor("Кто то ");
        for (String key : new String[]{"к","т","о","Русский","т","о","Русский"}) tap(boardControl(key));
        expectEditor("Кто то кто то ");
        openTypedField(android.text.InputType.TYPE_CLASS_TEXT,0);
        for (String key : new String[]{"н","к","Русский"}) tap(boardControl(key));
        expectEditor("Ну ");
        tap(boardControl("Удалить"));
        expectEditor("Нк");
        tap(boardControl("Русский"));
        expectEditor("Нк ");
        openTypedField(android.text.InputType.TYPE_CLASS_TEXT,0,"Превет",true);
        boardControl("Привет");
        tap(boardControl("Русский"));
        expectEditor("Привет ");
        tap(boardControl("Удалить"));
        expectEditor("Превет");
        tap(boardControl("Русский"));
        expectEditor("Превет ");
        for (String key : new String[]{"п","р","е","в","е","т","Русский"}) tap(boardControl(key));
        expectEditor("Превет превет ");
        openTypedField(android.text.InputType.TYPE_CLASS_TEXT,0,"Превет",true);
        tap(boardControl("Привет"));
        expectEditor("Привет ");
        launch();
        openEditor("undo punctuation correction");
        for (String key : new String[]{"п","р","е","в","е","т",","}) tap(boardControl(key));
        expectEditor("Привет, ");
        tap(boardControl("Удалить"));
        expectEditor("Превет");
        tap(boardControl("Русский"));
        expectEditor("Превет ");
        for (boolean legacy : new boolean[]{false,true}) {
            openTypedField(android.text.InputType.TYPE_CLASS_TEXT,0,"Превет, мир!",legacy);
            runOnMainSync(() -> typedInput.setSelection(3));
            tap(boardControl("Привет"));
            expectEditor("Привет, мир!");
            tap(boardControl("Удалить"));
            expectEditor("Превет, мир!");
        }
        openTypedField(android.text.InputType.TYPE_CLASS_TEXT,0,"Превет всем");
        runOnMainSync(() -> typedInput.setSelection(6));
        tap(boardControl("Привет"));
        expectEditor("Привет всем");
        openTypedField(android.text.InputType.TYPE_CLASS_TEXT,0,"Новый книга, привет!");
        runOnMainSync(() -> typedInput.setSelection(9));
        tap(boardControl("Новая книга"));
        expectEditor("Новая книга, привет!");
        tap(boardControl("Удалить"));
        expectEditor("Новый книга, привет!");
        openTypedField(android.text.InputType.TYPE_CLASS_TEXT,0,"Стекляный");
        boardControl("Стеклянный");
        tap(boardControl("Русский"));
        expectEditor("Стекляный ");
        tap(boardControl("Стеклянный"));
        expectEditor("Стеклянный ");
        tap(boardControl("Удалить"));
        expectEditor("Стекляный ");
        openTypedField(android.text.InputType.TYPE_CLASS_TEXT,0,"Они не был");
        tap(boardControl("Они не были"));
        expectEditor("Они не были ");
        tap(boardControl("Удалить"));
        expectEditor("Они не был");
        openTypedField(android.text.InputType.TYPE_CLASS_TEXT,0,"Я хочу что бы");
        boardControl("хочу, чтобы");
        tap(boardControl("Русский"));
        expectEditor("Я хочу что бы ");
        tap(boardControl("хочу, чтобы"));
        expectEditor("Я хочу, чтобы ");
        tap(boardControl("Удалить"));
        expectEditor("Я хочу что бы ");
        openTypedField(android.text.InputType.TYPE_CLASS_TEXT,0,"Мне все равно, спасибо");
        runOnMainSync(() -> typedInput.setSelection(10));
        tap(boardControl("всё равно"));
        expectEditor("Мне всё равно, спасибо");
        tap(boardControl("Удалить"));
        expectEditor("Мне все равно, спасибо");
        openTypedField(android.text.InputType.TYPE_CLASS_TEXT,0,"Имей ввиду");
        tap(boardControl("Имей в виду"));
        expectEditor("Имей в виду ");
        tap(boardControl("Удалить"));
        expectEditor("Имей ввиду");
        openTypedField(android.text.InputType.TYPE_CLASS_TEXT,0,"Привет Андрей");
        tap(boardControl("Привет, Андрей"));
        expectEditor("Привет, Андрей ");
        openTypedField(android.text.InputType.TYPE_CLASS_TEXT,0,"Она сказала «");
        tap(boardControl("сказала: «"));
        expectEditor("Она сказала: «");
        tap(boardControl("п"));
        expectEditor("Она сказала: «П");
        openTypedField(android.text.InputType.TYPE_CLASS_TEXT,0,"Превет");
        tap(boardControl("Привет"));
        expectEditor("Привет ");
        tap(boardControl("Удалить"));
        expectEditor("Превет");
        tap(boardControl("Русский"));
        expectEditor("Превет ");
        openTypedField(android.text.InputType.TYPE_CLASS_TEXT,0,"Доброеутро");
        boardControl("Доброе утро");
        tap(boardControl("Русский"));
        expectEditor("Доброе утро ");
        tap(boardControl("Удалить"));
        expectEditor("Доброеутро");
        openTypedField(android.text.InputType.TYPE_CLASS_TEXT,0,"Итого: 2+3");
        boardControl("= 5");
        tap(boardControl("Русский"));
        expectEditor("Итого: 5 ");
        tap(boardControl("Удалить"));
        expectEditor("Итого: 2+3");
        tap(boardControl("Русский"));
        expectEditor("Итого: 2+3 ");
        openTypedField(android.text.InputType.TYPE_CLASS_TEXT,0,"(готово");
        tap(boardControl("?123"));
        SystemClock.sleep(450);
        PointF exclamation = boardControl("!");
        require(exclamation.y > boardControl("1").y,"Long-press hint appeared as a standalone key");
        tap(exclamation);
        expectEditor("(готово! ");
        tap(boardControl(")"));
        expectEditor("(готово!) ");
        tap(boardControl("ABC"));
        SystemClock.sleep(450);
        tap(boardControl("ф"));
        expectEditor("(готово!) Ф");
        AccessibilityNodeInfo key = waitFor("exclamation as an alternative action",() -> {
            refreshNodes();
            return find(keyboard(),n -> n.getActionList().stream()
                    .anyMatch(a -> "Ввести !".equals(String.valueOf(a.getLabel()))));
        });
        for (AccessibilityNodeInfo.AccessibilityAction action : key.getActionList()) {
            if ("Ввести !".equals(String.valueOf(action.getLabel()))) {
                require(key.performAction(action.getId()),"Alternative action failed");
                break;
            }
        }
        expectEditor("(готово!) Ф! ");
        Bundle data = new Bundle();
        data.putString("stream","Neki: disabled auto caps, manual shift and comma spacing verified\n");
        sendStatus(0,data);
    }

    private void checkGlide() {
        ui.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK);
        SystemClock.sleep(600);
        launch();
        if (control("Жесты и подсказки") == null) {
            AccessibilityNodeInfo list = find(ui.getRootInActiveWindow(), AccessibilityNodeInfo::isScrollable);
            if (list != null) list.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD);
            SystemClock.sleep(600);
        }
        clickText("Жесты и подсказки");
        clickText("Вводить слова свайпом");
        waitFor("glide preferences",() -> text("Порог движения"));
        launch();
        openEditor("glide");
        swipeWord("привет","Привет",true);
        swipeWord("йхйхйхйхйхйх","Привет йхйхйхйхйхйх");
        tap(boardControl("Удалить"));
        expectEditor("Привет ");
        swipeWord("хахахаха","Привет хахахаха");
        tap(boardControl("Удалить"));
        expectEditor("Привет ");
        swipeWord("приступай","Привет приступай");
        tap(boardControl("Удалить"));
        expectEditor("Привет ");
        swipeWord("программирование","Привет программирование");
        tap(boardControl("Удалить"));
        expectEditor("Привет ");
        swipeWord("ктонибудь","Привет кто-нибудь");
        tap(boardControl("Удалить"));
        expectEditor("Привет ");
        swipeWord("появилось","Привет появилось");
        tap(boardControl("Русский"));
        expectEditor("Привет появилось ");
        openTypedField(android.text.InputType.TYPE_CLASS_TEXT,0,"Привет");
        dragKey("Русский",54);
        boardControl("English");
        SystemClock.sleep(700);
        swipeWord("hello","Привет hello");
        tap(boardControl("Удалить"));
        expectEditor("Привет");
        swipeWord("hello","Привет hello");
        tap(boardControl("a"));
        expectEditor("Привет hello a");
        tap(boardControl("Удалить"));
        expectEditor("Привет hello ");
        tap(boardControl("Удалить"));
        expectEditor("Привет hello");
        dragKey("English",-19);
        waitFor("short space swipe",() -> {
            refreshNodes();
            AccessibilityNodeInfo node = field();
            return node != null && node.getTextSelectionStart() == 11 ? node : null;
        });
        dragKey("English",19);
        waitFor("return to end",() -> {
            refreshNodes();
            AccessibilityNodeInfo node = field();
            return node != null && node.getTextSelectionStart() == 12 ? node : null;
        });
        dragDeleteBack(0);
        expectEditor("Привет hello");
        dragDeleteBack(48);
        expectEditor("Привет ");
        openTypedField(android.text.InputType.TYPE_CLASS_TEXT,0,"Привет hello");
        dragKey("Удалить",-48);
        waitFor("delete swipe",() -> {
            refreshNodes();
            AccessibilityNodeInfo node = field();
            return node != null && "Привет ".equals(String.valueOf(node.getText())) ? node : null;
        });
        Bundle data = new Bundle();
        tap(boardControl("Вернуть удалённое"));
        expectEditor("Привет hello");
        dragKey("Удалить",-48);
        expectEditor("Привет ");
        boardControl("Вернуть удалённое");
        tap(boardControl("a"));
        expectEditor("Привет a");
        refreshNodes();
        require(find(keyboard(),n -> "Вернуть удалённое".equals(String.valueOf(n.getText()))) == null,
                "Stale deletion remained after typing");
        data.putString("stream","Neki: Russian and English swipe input verified\n");
        sendStatus(0,data);
    }

    private void dragDeleteBack(float remainingDp) {
        PointF start = boardControl("Удалить");
        float density = getTargetContext().getResources().getDisplayMetrics().density;
        PointF far = new PointF(start.x-86*density,start.y);
        PointF end = new PointF(start.x-remainingDp*density,start.y);
        long down = SystemClock.uptimeMillis();
        injectAt(down,down,MotionEvent.ACTION_DOWN,true,start);
        SystemClock.sleep(55);
        injectAt(down,SystemClock.uptimeMillis(),MotionEvent.ACTION_MOVE,true,far);
        expectEditor("Привет hello");
        injectAt(down,SystemClock.uptimeMillis(),MotionEvent.ACTION_MOVE,true,end);
        injectAt(down,SystemClock.uptimeMillis(),MotionEvent.ACTION_UP,true,end);
    }

    private void dragKey(String label, float dxDp) {
        PointF start = boardControl(label);
        float density = getTargetContext().getResources().getDisplayMetrics().density;
        PointF end = new PointF(start.x+dxDp*density,start.y);
        long down = SystemClock.uptimeMillis();
        inject(down,MotionEvent.ACTION_DOWN,start);
        SystemClock.sleep(55);
        inject(down,MotionEvent.ACTION_MOVE,end);
        SystemClock.sleep(40);
        inject(down,MotionEvent.ACTION_UP,end);
    }

    private void swipeWord(String word, String expectedText) {
        swipeWord(word,expectedText,false);
    }

    private void swipeWord(String word, String expectedText, boolean checkPreview) {
        String expected = expectedText + " ";
        traceWord(word,expectedText,checkPreview);
        String actual = "";
        for (int i = 0; i < 30; i++) {
            SystemClock.sleep(100);
            refreshNodes();
            AccessibilityNodeInfo editor = field();
            if (editor != null) actual = String.valueOf(editor.getText());
            if (expected.equals(actual)) return;
        }
        throw new AssertionError("Swiped " + word + ", got " + actual + ", expected " + expected);
    }

    private void traceWord(String word,String expectedText,boolean checkPreview) {
        String initialText = checkPreview ? String.valueOf(field().getText()) : "";
        List<PointF> points = new ArrayList<>();
        for (int i = 0; i < word.length(); i++) {
            String letter = word.substring(i,i+1);
            points.add(center(waitFor("letter " + letter, () -> {
                refreshNodes();
                return find(keyboard(), n -> n.getText() != null && letter.equalsIgnoreCase(n.getText().toString()));
            })));
        }
        long down = SystemClock.uptimeMillis();
        // Each MOVE is a word vertex. Wait for dispatch before sending the next
        // one so a busy emulator cannot batch a whole out-and-back into one frame.
        injectAt(down,SystemClock.uptimeMillis(),MotionEvent.ACTION_DOWN,true,points.get(0));
        for (int i = 1; i < points.size(); i++) {
            SystemClock.sleep(60);
            injectAt(down,SystemClock.uptimeMillis(),MotionEvent.ACTION_MOVE,true,points.get(i));
        }
        if (checkPreview) {
            waitFor("word preview before lifting finger",() -> {
                refreshNodes();
                return find(keyboard(), n -> n.getText() != null && expectedText.contentEquals(n.getText()));
            });
            AccessibilityNodeInfo editor = field();
            require(editor != null && initialText.equals(String.valueOf(editor.getText())),
                "Swipe preview changed editor content before release");
        }
        SystemClock.sleep(60);
        injectAt(down,SystemClock.uptimeMillis(),MotionEvent.ACTION_UP,true,points.get(points.size()-1));
    }

    private void picture(String name) throws Exception { capture(name,true); }

    private void capture(String name,boolean ime) throws Exception {
        SystemClock.sleep(550);
        saveFrame(name,ime);
    }

    private void saveFrame(String name,boolean ime) throws Exception {
        refreshNodes();
        Rect clip = new Rect();
        if (ime) waitFor("IME for screenshot",this::keyboard).getBoundsInScreen(clip);
        android.graphics.Bitmap full = ui.takeScreenshot();
        if (!ime && full != null) clip.set(0,0,full.getWidth(),full.getHeight());
        require(full != null && clip.intersect(0,0,full.getWidth(),full.getHeight()),"Empty IME image");
        android.graphics.Bitmap board = android.graphics.Bitmap.createBitmap(full,clip.left,clip.top,clip.width(),clip.height());
        java.io.File dir = new java.io.File(getTargetContext().getExternalFilesDir(null),"panel-shots");
        require(dir.isDirectory() || dir.mkdirs(),"Cannot write test screenshots");
        try (java.io.FileOutputStream out = new java.io.FileOutputStream(new java.io.File(dir,profile+"-"+name+".png"))) {
            require(board.compress(android.graphics.Bitmap.CompressFormat.PNG,100,out),"Cannot encode IME image");
        }
        board.recycle();
        if (board != full) full.recycle();
    }

    // Sample the compositor at the actual system speed. Buffer cropped frames
    // and record their timestamps before PNG compression (including slow CI hosts).
    private void motionTap(String name,PointF point) throws Exception {
        motionTap(name,point,true);
    }

    private void motionTap(String name,PointF point,boolean ime) throws Exception {
        Rect r = new Rect();
        if (ime) waitFor("IME window",this::keyboard).getBoundsInScreen(r);
        List<android.graphics.Bitmap> frames = new ArrayList<>();
        List<Long> elapsed = new ArrayList<>();
        long start = 0;
        for (int i = 0; i < 12; i++) {
            if (i == 1) {
                tap(point);
                start = SystemClock.elapsedRealtime();
            }
            android.graphics.Bitmap screen = ui.takeScreenshot();
            long time = SystemClock.elapsedRealtime() - start;
            if (!ime && screen != null) r.set(0,0,screen.getWidth(),screen.getHeight()/2);
            require(screen != null && r.intersect(0,0,screen.getWidth(),screen.getHeight()),"Missing display frame");
            android.graphics.Bitmap frame = android.graphics.Bitmap.createBitmap(screen,r.left,r.top,r.width(),r.height());
            frames.add(frame);
            elapsed.add(i == 0 ? -1L : time);
            if (frame != screen) screen.recycle();
            if (i > 3 && (time > 800 || name.startsWith("empty-") || profile.equals("wide"))) break;
            SystemClock.sleep(14);
        }
        java.io.File dir = new java.io.File(getTargetContext().getExternalFilesDir(null),"panel-shots");
        require(dir.isDirectory() || dir.mkdirs(),"Cannot write motion samples");
        for (int i = 0; i < frames.size(); i++) {
            String file = profile+"-"+name+"-"+String.format(Locale.ROOT,"%02d",i)+"-"+elapsed.get(i)+"ms.png";
            try (java.io.FileOutputStream out = new java.io.FileOutputStream(new java.io.File(dir,file))) {
                require(frames.get(i).compress(android.graphics.Bitmap.CompressFormat.PNG,100,out),"PNG");
            }
            frames.get(i).recycle();
        }
        saveFrame(name+"-end",ime);
    }

    private void stableEmpty(String letter,String empty,String name) throws Exception {
        // After one tap the field text equals the key label. Keep using the
        // original physical key, not the first matching accessibility node.
        PointF key = boardControl(letter);
        for (int i=0;i<3;i++) {
            tap(key);
            SystemClock.sleep(230);
        }
        boardControl(letter+letter+letter);
        PointF initial = boardControl(empty);
        SystemClock.sleep(300); // include a settled reference frame before the next keystroke
        motionTap(name,key);
        for (int i=0;i<3;i++) {
            tap(key);
            refreshNodes();
            AccessibilityNodeInfo message = find(keyboard(),n -> empty.equals(String.valueOf(n.getText())));
            require(message != null && Math.abs(center(message).y-initial.y)<2,"Replaced empty state in "+name);
            SystemClock.sleep(85);
        }
        require(Math.abs(boardControl(letter).y-key.y)<2,"Keyboard height changed in "+name);
        panelTap("Очистить поиск");
        checkQueryTarget();
    }

    private void symbolMotion() throws Exception {
        symbolScenario = true;
        openTypedField(android.text.InputType.TYPE_CLASS_TEXT,0);
        panelTap("Эмодзи");
        String emoji = "👩🏽‍💻";
        PointF first = boardControl("🌼");
        PointF previous = boardControl(emoji);
        require(previous.x > first.x,"Test requires a non-leading recent");
        motionTap("emoji",previous);
        expectEditor(emoji);
        require(previous.equals(boardControl(emoji)),"Recent moved under the finger");
        tap(previous);
        expectEditor(emoji+emoji);
        panelTap("Назад к вводу");
        panelTap("Эмодзи");
        require(first.equals(boardControl(emoji)),"Recent did not move on reopening");
        openTypedField(android.text.InputType.TYPE_CLASS_TEXT,0);
        panelTap("Символы");
        panelTap("Стрелки");
        motionTap("unicode",boardControl("←"));
        expectEditor("←");
        openTypedField(android.text.InputType.TYPE_CLASS_TEXT,0);
        panelTap("Эмодзи");
        panelTap("(^‿^)");
        panelTap("Радость");
        motionTap("kaomoji",boardControl("(◕‿◕)"));
        expectEditor("(◕‿◕)");
        openTypedField(android.text.InputType.TYPE_CLASS_TEXT,0);
        tool("Темы");
        motionTap("palette",boardControl("Пульсар"));
        boardControl("Русский");
        checkQueryTarget();
    }

    private void longTap(String title) {
        PointF at = boardControl(title);
        long down = SystemClock.uptimeMillis();
        injectAt(down,down,MotionEvent.ACTION_DOWN,true,at);
        SystemClock.sleep(820);
        injectAt(down,SystemClock.uptimeMillis(),MotionEvent.ACTION_UP,true,at);
    }

    private void panelTap(String title) {
        tap(boardControl(title));
        SystemClock.sleep(350);
    }

    private void tool(String title) {
        panelTap("Инструменты");
        boardControl("Закреплено");
        for (int i=0;i<4;i++) {
            refreshNodes();
            AccessibilityNodeInfo node = find(keyboard(),n -> n.isVisibleToUser() &&
                (title.equals(n.getContentDescription()) || title.equals(String.valueOf(n.getText()))));
            Rect r = new Rect();
            if (node != null) node.getBoundsInScreen(r);
            AccessibilityNodeInfo scroll = find(keyboard(),AccessibilityNodeInfo::isScrollable);
            Rect viewport = new Rect();
            if (scroll != null) scroll.getBoundsInScreen(viewport);
            // A partly visible caption near the navigation bar is not a safe tap target.
            if (r.height() >= 22 && (scroll == null || r.bottom + 12 <= viewport.bottom)) break;
            if (scroll == null || !scroll.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) break;
            SystemClock.sleep(550);
        }
        if (profile.equals("mlkit")) {
            try { saveFrame("before-tools",false); }
            catch (Exception e) { throw new AssertionError(e); }
        }
        if (title.equals("Переводчик") && (profile.equals("dark") || profile.equals("wide"))) {
            try { motionTap("translation",boardControl(title)); }
            catch (Exception e) { throw new AssertionError(e); }
        } else panelTap(title);
    }

    private void checkQueryTarget() {
        runOnMainSync(() -> require(typedInput != null && typedInput.getText().length() == 0,
            "A panel gesture changed the target editor"));
    }

    private void searchGesture(String word, String lang) {
        boardControl(lang);
        SystemClock.sleep(550);
        traceWord(word,word,false);
        boardControl(word);
        checkQueryTarget();
        panelTap(lang);
        panelTap(word.substring(0,1));
        boardControl(word+" "+word.charAt(0));
        panelTap("Удалить");
        panelTap("Удалить");
        boardControl(word);
        panelTap("Удалить");
        boardControl(word.substring(0,word.length()-1));
        checkQueryTarget();
        panelTap("Очистить поиск");
    }

    private void typeSum() {
        panelTap("?123");
        panelTap("2");
        // Both one-handed and floating controls also have a "+" button.
        // The arithmetic key is in the symbol row with the ampersand.
        PointF before = boardControl("&"), after = boardControl("/");
        PointF plus = center(waitFor("arithmetic plus key",() -> {
            refreshNodes();
            return find(keyboard(),node -> {
                if (!"+".equals(String.valueOf(node.getText()))) return false;
                Rect bounds = new Rect();
                node.getBoundsInScreen(bounds);
                return bounds.top <= before.y && before.y < bounds.bottom &&
                    before.x < bounds.centerX() && bounds.centerX() < after.x;
            });
        }));
        tap(plus);
        SystemClock.sleep(350);
        panelTap("2");
    }

    private volatile byte[] pastedImage;
    private void checkCopiedImages() throws Exception {
        launch();
        runOnMainSync(() -> {
            typedInput = new android.widget.EditText(host) {
                @Override public android.view.inputmethod.InputConnection onCreateInputConnection(
                        android.view.inputmethod.EditorInfo info) {
                    android.view.inputmethod.InputConnection base = super.onCreateInputConnection(info);
                    info.contentMimeTypes = new String[]{"image/*"};
                    return new android.view.inputmethod.InputConnectionWrapper(base,false) {
                        @Override public boolean commitContent(android.view.inputmethod.InputContentInfo item,
                                int flags, Bundle opts) {
                            if ((flags & INPUT_CONTENT_GRANT_READ_URI_PERMISSION) == 0) return false;
                            try (java.io.InputStream in = host.getContentResolver().openInputStream(item.getContentUri())) {
                                pastedImage = in.readAllBytes();
                                return true;
                            } catch (java.io.IOException e) { return false; }
                        }
                    };
                }
            };
            host.setContentView(typedInput,new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,300));
            typedInput.requestFocus();
            typedInput.post(() -> host.getSystemService(android.view.inputmethod.InputMethodManager.class)
                    .showSoftInput(typedInput,0));
        });
        openEditor("image receiver");
        android.content.ContentResolver resolver = host.getContentResolver();
        for (String ext : new String[]{"png","jpeg","webp"}) {
            android.graphics.Bitmap bitmap = android.graphics.Bitmap.createBitmap(260,480,android.graphics.Bitmap.Config.ARGB_8888);
            bitmap.eraseColor(android.graphics.Color.CYAN);
            java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
            require(bitmap.compress(android.graphics.Bitmap.CompressFormat.valueOf(ext.toUpperCase(Locale.ROOT)),93,bytes),"encode "+ext);
            bitmap.recycle();
            byte[] source = bytes.toByteArray();
            android.content.ContentValues values = new android.content.ContentValues();
            values.put("_display_name","neki_clip."+ext);
            values.put("mime_type","image/"+ext);
            android.net.Uri uri = resolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI,values);
            try {
                try (java.io.OutputStream out = resolver.openOutputStream(uri)) { out.write(source); }
                String mime = ext.equals("jpeg") ? "application/octet-stream" : ext.equals("png") ? "image/*" : "image/webp";
                android.content.ClipData data = new android.content.ClipData("photo",new String[]{mime},new android.content.ClipData.Item(uri));
                runOnMainSync(() -> host.getSystemService(android.content.ClipboardManager.class).setPrimaryClip(data));
                waitFor("private copy of "+ext,() -> {
                    java.io.File[] files = new java.io.File(host.getFilesDir(),"clipboard").listFiles();
                    if (files != null) for (java.io.File f : files) {
                        if (!f.getName().endsWith(ext.equals("jpeg") ? ".jpg" : "."+ext) || f.length()!=source.length) continue;
                        try { if (java.util.Arrays.equals(source,java.nio.file.Files.readAllBytes(f.toPath()))) return f; }
                        catch (java.io.IOException ignored) {}
                    }
                    return null;
                });
            } finally { resolver.delete(uri,null,null); }
            panelTap("Буфер обмена");
            boardControl("Фото");
            boardControl("Изображение");
            if (ext.equals("png")) picture("copied-image");
            pastedImage = null;
            panelTap("Фото");
            waitFor("commitContent "+ext,() -> pastedImage);
            require(java.util.Arrays.equals(source,pastedImage),"Image bytes changed: "+ext);
            panelTap("К буквам");
        }
    }

    private void studioMotion() throws Exception {
        launch();
        clickText("Оформление");
        waitFor("builder button",() -> control("Конструктор тем"));
        SystemClock.sleep(1600);
        Rect expanded = new Rect();
        control("Конструктор тем").getBoundsInScreen(expanded);
        capture("appearance",false);
        tap(center(waitFor("collapse",() -> described("Свернуть предпросмотр"))));
        // Capture the display first. PNG encoding between grabs can miss the entire transition.
        List<android.graphics.Bitmap> sequence = new ArrayList<>();
        for (int i=0;i<10;i++) {
            android.graphics.Bitmap image = ui.takeScreenshot();
            if (image != null) sequence.add(image);
            SystemClock.sleep(12);
        }
        java.io.File dir = new java.io.File(getTargetContext().getExternalFilesDir(null),"panel-shots");
        for (int i=0;i<sequence.size();i++) {
            android.graphics.Bitmap image = sequence.get(i);
            try (java.io.FileOutputStream file = new java.io.FileOutputStream(new java.io.File(dir,"motion-step-"+i+".png"))) {
                image.compress(android.graphics.Bitmap.CompressFormat.PNG,100,file);
            }
            image.recycle();
        }
        require(sequence.size() >= 3,"No display frames");
        waitFor("preview hidden",() -> text("Нажмите любую букву") == null ? Boolean.TRUE : null);
        capture("collapsed",false);
        Rect folded = new Rect();
        control("Конструктор тем").getBoundsInScreen(folded);
        require(folded.top < expanded.top,"Preview didn't release space");
        tap(center(waitFor("show preview",() -> described("Показать предпросмотр"))));
        waitFor("restored builder position",() -> {
            AccessibilityNodeInfo builder = control("Конструктор тем");
            if (builder == null) return null;
            Rect r = new Rect();
            builder.getBoundsInScreen(r);
            return Math.abs(r.top-expanded.top) < 3 ? builder : null;
        });
        capture("restored",false);
        motionTap("studio-palette",center(waitFor("palette",() -> control("Фисташка"))),false);
        tap(center(waitFor("undo palette",() -> described("Отменить изменение"))));
        SystemClock.sleep(950);
        symbolMotion();
    }

    private void panelGallery() throws Exception {
        symbolScenario = true;
        boolean light = profile.equals("light");
        if (profile.equals("dark") || profile.equals("custom")) {
            launch();
            capture("home",false);
            clickText("Клавиши");
            waitFor("shape gallery",() -> text("Все формы"));
            if (profile.equals("custom")) {
                for (String label : new String[]{"Оформление","Клавиши","Шрифты","Нажатия","Мои темы"}) {
                    waitFor("large font Studio tab " + label,() -> described(label));
                }
            }
            capture("studio",false);
            tap(center(waitFor("collapse",() -> described("Свернуть предпросмотр"))));
            waitFor("collapsed",() -> described("Показать предпросмотр"));
            capture("shapes",false);
            if (profile.equals("dark")) {
                clickText("Своя форма");
                waitFor("corner controls",() -> control("По рядам"));
                clickText("По рядам");
                capture("corner-group",false);
                waitFor("active row group",() -> {
                    AccessibilityNodeInfo option = control("По рядам");
                    return option != null && (option.isChecked() || option.isSelected()) ? option : null;
                });
                tap(center(waitFor("restore shape",() -> described("Отменить изменение"))));
                waitFor("preset gallery restored",() -> text("Все формы"));
            }
            tap(center(waitFor("expand",() -> described("Показать предпросмотр"))));
            waitFor("preview returned",() -> text("Нажмите любую букву"));
            launch();
            findSetting("размер текста интерфейса","Размер текста интерфейса");
            waitFor("interface tab",() -> text("Размер текста интерфейса"));
            capture("type",false);
            launch();
            clickText("Ввод");
            waitFor("glide settings",() -> text("Вводить слова свайпом"));
            capture("input",false);
        }
        if (profile.equals("wide")) {
            require(ui.setRotation(UiAutomation.ROTATION_FREEZE_90),"Landscape");
            SystemClock.sleep(1000);
        }
        openTypedField(android.text.InputType.TYPE_CLASS_TEXT,0);
        boardControl("Русский");
        if (profile.equals("wide")) require(!android.animation.ValueAnimator.areAnimatorsEnabled(),
                "Motion not disabled after opening the IME");
        picture("board");
        panelTap("?123");
        boardControl("ABC");
        picture("symbols-layout");
        panelTap("ABC");
        motionTap("tools-open",boardControl("Инструменты"));
        require(boardControl("Закреплено").y < boardControl("Буфер").y,"First tool row hidden behind header");
        picture("tools");
        panelTap("К буквам");
        panelTap("Эмодзи");
        // On short IMEs the recent row can fill the viewport. Navigate to the lazy section before asserting its contents.
        boardControl("🌼");
        if (!light && !profile.equals("dark")) {
            panelTap("Лица");
            boardControl("😀");
            panelTap("Недавние");
            boardControl("🌼");
        } else boardControl("😀");
        picture("emoji");
        if (profile.equals("dark")) {
            boardControl("🌼");
            panelTap("Мои");
            panelTap("Отображение");
            panelTap("Средний");
            boardControl("Создать коллекцию");
            picture("skin");
            panelTap("Без оттенка");
            panelTap("Отображение");
            panelTap("К категориям");
            boardControl("🌼");
            refreshNodes();
            require(find(keyboard(),n -> String.valueOf(n.getText()).matches("(?s).*U[+].*1FAE[FA].*")) == null,
                "Unrenderable recent emoji in supported-only mode");
        }
        if (light) {
            panelTap("(^‿^)");
            boardControl("Радость");
            panelTap("К категориям");
            panelTap("Мои");
            panelTap("Символы");
            panelTap("Избранное");
            boardControl("★");
            panelTap("К категориям");
            panelTap("Эмодзи");
            panelTap("Каомодзи");
            panelTap("Фильтры каомодзи");
            panelTap("До 8 знаков");
            boardControl("Радость");
            picture("kaomoji-filters");
            panelTap("Готово");
            panelTap("Радость");
            boardControl("(◕‿◕)");
            picture("kaomoji");
            panelTap("Поиск каомодзи");
            stableEmpty("ц","Нет совпадений. Измените запрос или фильтр.","empty-kaomoji");
            panelTap("Закрыть поиск");
            panelTap("К категориям");
            panelTap("Отображение");
            boardControl("Создать коллекцию");
            picture("emoji-settings");
            panelTap("Отображение");
            panelTap("Создать коллекцию");
            picture("new-collection");
            for (String key : new String[]{"к","о","т"}) panelTap(key);
            panelTap("Создать «кот»");
            boardControl("кот · 0");
            picture("mine");
            panelTap("К категориям");
            longTap("😀");
            panelTap("В избранное");
            panelTap("+ Коллекция");
            panelTap("+ кот");
            boardControl("− кот");
            panelTap("Закрыть сведения");
            panelTap("Мои");
            panelTap("кот · 1");
            boardControl("😀");
            panelTap("К категориям");
            panelTap("К категориям");
            panelTap("Поиск эмодзи");
            stableEmpty("ц","Нет совпадений. Измените запрос или фильтр.","empty-emoji");
            searchGesture("привет","Русский");
            for (String key : new String[]{"ц","в","е","т","о","к"}) panelTap(key);
            boardControl("🌸");
            picture("emoji-search");
            panelTap("Закрыть поиск");
            panelTap("Люди");
            boardControl("Люди и жесты");
            longTap("👋");
            boardControl("Вставить 👋🏽");
            picture("tones");
            panelTap("Закрыть сведения");
            for (int step=0; step<3; step++) {
                refreshNodes();
                AccessibilityNodeInfo strip = find(keyboard(),n ->
                    String.valueOf(n.getContentDescription()).startsWith("Категории эмодзи ·"));
                if (strip == null || !strip.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) break;
                SystemClock.sleep(700);
            }
            PointF last = boardControl("Флаги");
            require(last.x < boardControl("Удалить символ").x,"Last emoji tab overlaps delete");
            panelTap("Флаги");
            boardControl("Категории эмодзи · Флаги");
            picture("flags");
        } else {
            panelTap("Поиск эмодзи");
            for (String key : new String[]{"ц","в","е","т","о","к"}) panelTap(key);
            if (!profile.equals("dark")) {
                // Returning through the recent tab scoped search to history.
                boardControl("🌼");
                panelTap("Все");
            }
            boardControl("🌸");
            picture("emoji-search");
            checkQueryTarget();
            panelTap("Закрыть поиск");
        }
        boardControl("Сетка эмодзи");
        panelTap("Назад к вводу");
        panelTap("Символы");
        boardControl("Все блоки Unicode");
        picture("unicode");
        if (light) {
            panelTap("Коллекции");
            boardControl("Символы");
            picture("mine-symbols");
            panelTap("К категориям");
            boardControl("Все блоки Unicode");
        }
        if (light) {
            panelTap("Стрелки");
            boardControl("←");
            picture("arrows");
            panelTap("Только доступные в шрифте");
            boardControl("←");
            picture("unicode-filters");
            panelTap("Готово");
            longTap("←");
            boardControl("LEFTWARDS ARROW");
            boardControl("U+2190");
            picture("details");
            panelTap("Закрыть сведения");
            panelTap("К категориям");
            panelTap("Типографика");
            panelTap("Невидимые знаки");
            boardControl("ZWJ");
            picture("invisible");
            panelTap("К категориям");
            panelTap("К категориям");
            panelTap("Все блоки Unicode");
            boardControl("Basic Latin");
            picture("blocks");
            panelTap("Поиск блоков");
            searchGesture("привет","Русский");
            for (String key : new String[]{"к","и","р"}) panelTap(key);
            boardControl("Cyrillic");
            panelTap("Закрыть поиск");
            panelTap("К категориям");
            panelTap("Поиск Unicode");
            stableEmpty("ц","Нет совпадений. Измените запрос или фильтр.","empty-unicode");
            panelTap("Сменить язык");
            searchGesture("hello","English");
            for (String key : new String[]{"s","t","a","r"}) panelTap(key);
            boardControl("★");
            picture("unicode-search");
            panelTap("Закрыть поиск");
        } else {
            panelTap("Поиск Unicode");
            for (String key : new String[]{"з","в","е","з","д","а"}) panelTap(key);
            boardControl("★");
            picture("unicode-search");
            checkQueryTarget();
            panelTap("Закрыть поиск");
        }
        boardControl("Все блоки Unicode");
        panelTap("Назад к вводу");
        if (light) motionTap("clips-open",boardControl("Буфер обмена"));
        else panelTap("Буфер обмена");
        boardControl("Встреча в пятницу в 18:00");
        picture("clips");
        if (profile.equals("dark")) {
            longTap("Встреча в пятницу в 18:00");
            panelTap("Папка");
            boardControl("Переместить");
            picture("folder");
            panelTap("Отмена");
            panelTap("К записям");
        }
        if (light) {
            longTap("Встреча в пятницу в 18:00");
            boardControl("Открепить");
            picture("clip-actions");
            panelTap("Папка");
            panelTap("Новая папка");
            for (String key : new String[]{"t","e","s","t"}) panelTap(key);
            checkQueryTarget();
            panelTap("Выбрать папку");
            boardControl("test");
            picture("folder");
            panelTap("Переместить");
            boardControl("Закреплено · test");
            longTap("Снимок экрана");
            panelTap("Папка");
            panelTap("test");
            panelTap("Отмена");
            panelTap("Папка");
            boardControl("Сейчас · Без папки");
            panelTap("test");
            panelTap("Переместить");
            boardControl("test");
            checkQueryTarget();
            panelTap("Ещё действия");
            panelTap("Убрать повторы");
            boardControl("Отмена");
            picture("duplicates");
            panelTap("Отмена");
            panelTap("К записям");
            panelTap("Ссылки");
            boardControl("https://example.org/neki");
            panelTap("Поиск в буфере");
            stableEmpty("x","Совпадений нет","empty-clips");
            searchGesture("hello","English");
            float keyY = boardControl("English").y;
            for (String letter : new String[]{"n","e","k","i"}) panelTap(letter);
            boardControl("https://example.org/neki");
            picture("clips-search");
            require(Math.abs(boardControl("English").y - keyY) < 2,"Clip results moved keys");
            panelTap("https://example.org/neki");
            expectEditor("https://example.org/neki");
            boardControl("neki");
            panelTap("Назад к панели");
            boardControl("https://example.org/neki");
        }
        panelTap("К буквам");
        if (light) openTypedField(android.text.InputType.TYPE_CLASS_TEXT,0);
        String[][] pages = {{"Правка текста","edit"},{"Шрифты","fonts"},{"Шаблоны","macros"},
            {"Темы","themes"},{"Переводчик","translate"},{"Цифровая","numpad"}};
        for (String[] page : pages) {
            tool(page[0]);
            picture(page[1]);
            if ((light || profile.equals("dark")) && page[1].equals("edit")) {
                require(boardControl("Курсор").y < boardControl("Выделение").y &&
                        boardControl("Выделение").y < boardControl("Буфер обмена").y &&
                        boardControl("Буфер обмена").y < boardControl("Без стиля").y,"Unreachable editing group");
            }
            if (profile.equals("custom") && page[1].equals("edit")) {
                refreshNodes();
                AccessibilityNodeInfo list = find(keyboard(),n -> n.isScrollable() &&
                        n.getActionList().contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD));
                require(list != null && list.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD),"Scroll floating edit");
                SystemClock.sleep(750);
                boardControl("Без стиля");
                picture("edit-bottom");
            }
            if (light && page[1].equals("fonts")) {
                panelTap("Кириллица");
                picture("cyrillic");
                panelTap("Ввести фразу");
                searchGesture("hello","English");
                panelTap("Сменить язык");
                searchGesture("привет","Русский");
                PointF letterKey = boardControl("ж");
                StringBuilder phrase = new StringBuilder();
                for (int i=0;i<38;i++) {
                    tap(letterKey);
                    SystemClock.sleep(120);
                    phrase.append("ж");
                    boardControl(phrase.toString());
                }
                checkQueryTarget();
                picture("long-phrase");
                panelTap("Подчёркнутый");
                expectEditor(phrase.toString().replace("ж","ж\u0332"));
            }
            if (light && page[1].equals("translate")) {
                panelTap("Ввести текст");
                boardControl("Русский");
                traceWord("привет","Привет",false);
                boardControl("Привет ");
                panelTap(",");
                boardControl("Привет, ");
                checkQueryTarget();
                panelTap("Очистить поиск");
                panelTap("Сменить язык");
                traceWord("hello","Hello",false);
                boardControl("Hello ");
                panelTap("Удалить");
                boardControl("Ввести текст");
                checkQueryTarget();
                panelTap("Сменить язык");
            }
            if (light && page[1].equals("macros")) {
                panelTap("Создать шаблон");
                panelTap("к");
                panelTap("Сокращение");
                panelTap("я");
                panelTap("Текст");
                panelTap("ю");
                picture("new-template");
                panelTap("Сохранить");
                boardControl("к");
                longTap("к");
                boardControl("Изменить шаблон");
                panelTap("ф");
                boardControl("кф│");
                panelTap("Отменить шаблон");
                boardControl("Не сохранено");
                panelTap("Выйти");
                checkQueryTarget();
                panelTap("Общение");
                panelTap("Поиск шаблонов");
                searchGesture("привет","Русский");
                for (String letter : new String[]{"д","а","т","а"}) panelTap(letter);
                boardControl("Нет совпадений");
                panelTap("Очистить поиск");
                for (String letter : new String[]{"с","п","с"}) panelTap(letter);
                boardControl("Благодарность");
                picture("macros-search");
                panelTap("Благодарность");
                expectEditor("Спасибо за помощь!");
                boardControl("спс");
            }
            if (light && (page[1].equals("fonts") || page[1].equals("macros") || page[1].equals("translate")))
                panelTap("Назад к панели");
            refreshNodes();
            require(find(keyboard(),n -> "АБВ".equals(String.valueOf(n.getText()))) == null,"Duplicated alphabet exit");
            if (profile.equals("dark") && page[1].equals("translate"))
                motionTap("translation-back",boardControl("К инструментам"));
            else panelTap("К инструментам");
            panelTap("К буквам");
            if (light && (page[1].equals("macros") || page[1].equals("fonts"))) openTypedField(android.text.InputType.TYPE_CLASS_TEXT,0);
        }
        if (light) {
            checkQueryTarget();
            panelTap("ф");
            expectEditor("Ф");
            panelTap("Удалить");
            checkQueryTarget();
            panelTap("Символы");
            panelTap("Типографика");
            panelTap("Невидимые знаки");
            panelTap("ZWJ");
            runOnMainSync(() -> require("\u200D".contentEquals(typedInput.getText()),"Inserted a placeholder instead of ZWJ"));
            panelTap("Удалить символ");
            checkQueryTarget();
            panelTap("К категориям");
            panelTap("К категориям");
            panelTap("Назад к вводу");
            panelTap("Эмодзи");
            boardControl("🌼");
            refreshNodes();
            require(find(keyboard(),n -> "★".equals(String.valueOf(n.getText())) ||
                "ZWJ".equals(String.valueOf(n.getText()))) == null,"Unicode items leaked into emoji history");
            motionTap("emoji",boardControl("🌼"));
            expectEditor("🌼");
        }
        if (!profile.equals("wide")) {
            openTypedField(android.text.InputType.TYPE_CLASS_TEXT,0);
            panelTap("Буфер обмена");
            panelTap("Поиск в буфере");
            typeSum();
            boardControl("2+2");
            panelTap("Русский");
            panelTap("2");
            boardControl("2+2 2");
            checkQueryTarget();
            panelTap("Назад к панели");
            panelTap("К буквам");
            typeSum();
            expectEditor("2+2");
            if (!profile.equals("dark")) boardControl("= 4");
            else {
                SystemClock.sleep(600);
                refreshNodes();
                require(find(keyboard(),n -> "= 4".equals(String.valueOf(n.getText()))) == null,
                    "Disabled calculator offered an answer");
            }
            panelTap("Русский");
            expectEditor(light ? "4 " : "2+2 ");
        }
        if (light) checkCopiedImages();
        if (profile.equals("wide")) {
            panelTap("Эмодзи");
            PointF flower = boardControl("🌼");
            SystemClock.sleep(450);
            motionTap("emoji",flower);
            expectEditor("🌼");
            require(flower.equals(boardControl("🌼")),"Disabled motion changed the position of a recent");
            ui.setRotation(UiAutomation.ROTATION_UNFREEZE);
        }
    }

    private void runBurst(String mode) throws InterruptedException {
        // Keep the timing probe in the test APK. Accessibility events can be
        // coalesced and are not timestamps for edits in the receiving widget.
        changes.clear();
        runOnMainSync(() -> {
            android.widget.EditText probe = new android.widget.EditText(host);
            probe.setInputType(android.text.InputType.TYPE_CLASS_TEXT |
                    android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES |
                    android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE);
            probe.addTextChangedListener(new android.text.TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {
                    if (count > 0) changes.keySet().removeIf(i -> i > start);
                }
                @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                    if (count > 0) changes.put(s.length(),SystemClock.uptimeMillis());
                }
                @Override public void afterTextChanged(android.text.Editable s) {
                    if (s.length() == 0) changes.clear();
                }
            });
            host.setContentView(probe);
        });
        waitForIdleSync();
        openEditor(mode);
        commits.clear();
        frames.clear();
        List<Long> input = new ArrayList<>(), layout = new ArrayList<>(), draw = new ArrayList<>(), gpu = new ArrayList<>();
        late = 0;
        lostReports = 0;
        keyboardWindow = null;
        List<PointF> keys = keyPositions();
        HandlerThread thread = new HandlerThread("frame-metrics");
        thread.start();
        java.util.concurrent.atomic.AtomicInteger received = new java.util.concurrent.atomic.AtomicInteger();
        int idleFrames;
        Window.OnFrameMetricsAvailableListener listener = (window, frame, dropped) -> {
            received.incrementAndGet();
            long duration = frame.getMetric(FrameMetrics.TOTAL_DURATION);
            long deadline = frame.getMetric(FrameMetrics.DEADLINE);
            input.add(frame.getMetric(FrameMetrics.INPUT_HANDLING_DURATION)/1_000_000);
            layout.add(frame.getMetric(FrameMetrics.LAYOUT_MEASURE_DURATION)/1_000_000);
            draw.add(frame.getMetric(FrameMetrics.DRAW_DURATION)/1_000_000);
            gpu.add(frame.getMetric(FrameMetrics.GPU_DURATION)/1_000_000);
            frames.add(duration / 1_000_000);
            if (deadline > 0 && duration > deadline) late++;
            lostReports += dropped;
        };
        runOnMainSync(() -> {
            for (View root : WindowInspector.getGlobalWindowViews()) {
                keyboardWindow = imeWindow(root);
                if (keyboardWindow != null) {
                    keyboardWindow.addOnFrameMetricsAvailableListener(listener,new Handler(thread.getLooper()));
                    break;
                }
            }
        });
        StringBuilder sample = new StringBuilder();
        long[] cpu = new long[2];
        runOnMainSync(() -> cpu[0] = android.os.Debug.threadCpuTimeNanos());
        try {
            for (int i = 0; i < 8; i++) {
                sample.append(ROW);
                for (int j = 0; j < keys.size(); j += 2) pair(keys.get(j),keys.get(j+1));
            }
            // Wait for the last spring, key preview and particles to settle, then sample the IME only.
            SystemClock.sleep(1700);
            runOnMainSync(() -> cpu[1] = android.os.Debug.threadCpuTimeNanos());
            int settled = received.get();
            SystemClock.sleep(1000);
            idleFrames = received.get() - settled;
        } finally {
            if (keyboardWindow != null) {
                runOnMainSync(() -> keyboardWindow.removeOnFrameMetricsAvailableListener(listener));
            }
            thread.quitSafely();
            thread.join(2000);
        }
        long elapsed = commits.get(commits.size()-1) - commits.get(0);
        String expected = sample.substring(0,1).toUpperCase(Locale.ROOT) + sample.substring(1);
        String actual = "";
        for (int i = 0; i < 30; i++) {
            SystemClock.sleep(100);
            refreshNodes();
            AccessibilityNodeInfo node = field();
            if (node != null && node.getText() != null) actual = node.getText().toString();
            if (actual.length() >= expected.length()) break;
        }
        require(expected.equals(actual), "Editor mismatch, expected " + expected + ", found " + actual);
        List<PointF> after = keyPositions();
        for (int i = 0; i < keys.size(); i++) {
            require(Math.abs(after.get(i).y - keys.get(i).y) <= 3f,"Row moved " + keys + " to " + after);
        }
        List<Long> times = new ArrayList<>();
        for (int i = 0; i < commits.size(); i++) {
            Long event = changes.get(i+1);
            if (event != null && event >= commits.get(i)) times.add(event - commits.get(i));
        }
        require(times.size() == expected.length(),"Missing editor timestamps: " + times.size());
        require(!frames.isEmpty(),"Missing IME frame metrics");
        Bundle data = new Bundle();
        data.putString("stream","Neki: " + mode + " verified " + actual.length() + " characters in " + elapsed +
                "ms, down to editor change " + stats(times) + ", IME frames " + stats(frames) +
                ", input " + stats(input) + ", layout " + stats(layout) + ", draw " + stats(draw) + ", GPU " + stats(gpu) +
                ", missed deadlines=" + late + ", lost reports=" + lostReports + ", idle frames/s=" + idleFrames +
                ", UI CPU ms=" + (cpu[1] - cpu[0]) / 1_000_000 + "\n");
        sendStatus(0,data);
        if (mode.equals("fast")) verifyDirectPress(keys.get(0),expected + "ф");
        else {
            PointF same = keys.get(0);
            long down = SystemClock.uptimeMillis();
            int second = 1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT;
            inject(down,MotionEvent.ACTION_DOWN,same);
            for (int n = 0; n < 2; n++) {
                SystemClock.sleep(40);
                inject(down,MotionEvent.ACTION_POINTER_DOWN | second,same,same);
                SystemClock.sleep(30);
                inject(down,MotionEvent.ACTION_POINTER_UP | second,same,same);
            }
            inject(down,MotionEvent.ACTION_UP,same);
            waitFor("same key with two thumbs",() -> {
                refreshNodes();
                AccessibilityNodeInfo editor = field();
                return editor != null && (expected + "ффф").equals(String.valueOf(editor.getText())) ? editor : null;
            });
            verifyDirectPress(keys.get(0),expected + "фффф");
        }
    }

    private void verifyDirectPress(PointF key, String expected) {
        long down = SystemClock.uptimeMillis();
        inject(down,MotionEvent.ACTION_DOWN,key);
        try {
            waitFor("input before finger release",() -> {
                refreshNodes();
                AccessibilityNodeInfo editor = field();
                return editor != null && expected.equals(String.valueOf(editor.getText())) ? editor : null;
            });
        } finally {
            inject(down,MotionEvent.ACTION_UP,key);
        }
        waitForIdleSync();
        SystemClock.sleep(350);
        refreshNodes();
        require(expected.equals(String.valueOf(field().getText())),"Duplicate letter on release");
        Bundle data = new Bundle();
        data.putString("stream","Neki: immediate key committed exactly once before release\n");
        sendStatus(0,data);
    }

    private static String stats(List<Long> data) {
        if (data.isEmpty()) return "no samples";
        Collections.sort(data);
        int n = data.size();
        return "n=" + n + ",p50=" + data.get((n-1)/2) + "ms,p95=" + data.get((n-1)*95/100) + "ms";
    }

    // Compose can expose text on a child of the node holding the action.
    private AccessibilityNodeInfo control(String title) {
        AccessibilityNodeInfo node = text(title);
        while (node != null && !node.isClickable()) node = node.getParent();
        return node;
    }

    private void clickText(String title) {
        AccessibilityNodeInfo target = waitFor(title,() -> control(title));
        require(target.performAction(AccessibilityNodeInfo.ACTION_CLICK),"Click failed: " + title);
    }

    private void checkMotion(boolean enabled) {
        String label = "Проваливание клавиш";
        String actual = "";
        for (int attempt = 0; attempt < 30; attempt++) {
            AccessibilityNodeInfo node = control(label);
            boolean depth = text("Глубина") != null;
            if (node != null && node.isCheckable() && node.isChecked() == enabled && depth == enabled) return;
            actual = "depth visible=" + depth + ", switch=" + (node == null ? "absent" :
                    node.getClassName() + " checked=" + node.isChecked() + " checkable=" + node.isCheckable());
            SystemClock.sleep(150);
        }
        throw new AssertionError("Expected motion " + enabled + ", " + actual);
    }

    private void checkThemeLibrary() {
        launch();
        clickText(dev.neki.BuildConfig.VERSION_NAME);
        waitFor("change log",() -> text("Что нового"));
        clickText("Проверить подпись APK");
        waitFor("installed certificate",() -> {
            refreshNodes();
            return find(ui.getRootInActiveWindow(),n -> n.getText() != null && (certificate.isEmpty()
                    ? n.getText().toString().matches("[0-9a-f]{64}") : certificate.contentEquals(n.getText())));
        });
        clickText("Закрыть");
        clickText("Оформление");
        clickText("Элементы");
        clickText("Буквы");
        waitFor("color editor",() -> text("HSV"));
        waitFor("keyboard inside color editor",() -> text("Нажмите любую букву"));
        clickText("RGB");
        waitFor("RGB sliders",() -> text("Красный"));
        clickText("Отмена");
        waitFor("design controls",() -> text("Цвета элементов"));
        clickText("Сохранить");
        Bundle args = new Bundle();
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,"Neki 111");
        waitFor("theme name",() -> {
            refreshNodes();
            AccessibilityNodeInfo input = field();
            return input != null && input.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT,args)
                    ? input : null;
        });
        waitFor("named theme",() -> text("Neki 111"));
        clickText("Сохранить тему");
        waitFor("saved theme dialog dismissed",() -> text("Цвета элементов"));
        launch();
        clickText("Мои темы");
        waitFor("saved theme after reopening",() -> text("Neki 111"));
        waitFor("selected theme indicator",() -> described("Текущая тема"));
        clickText("Конструктор тем");
        waitFor("interactive paint preview",() -> text("Выберите клавишу или фон"));
        tap(center(waitFor("type in preview",() -> described("Пробный набор"))));
        waitFor("typing mode",() -> text("Нажмите любую букву"));
        tap(center(waitFor("return to color picker",() -> described("Выбирать цвета"))));
        waitFor("color mode",() -> text("Выберите клавишу или фон"));
        clickText("Микс");
        waitFor("style gallery",() -> described("Готовые стили"));
        clickText("Пульсар");
        tap(center(waitFor("undo interactive theme",() -> described("Отменить правку"))));
        // New looks are prepended. Compose only exposes visible cards to accessibility.
        for (int page = 0; page < 18 && control("Сакура") == null; page++) {
            AccessibilityNodeInfo gallery = waitFor("scrollable styles",() -> described("Готовые стили"));
            if (!gallery.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) break;
            SystemClock.sleep(550);
        }
        clickText("Сакура");
        waitFor("draft can be applied",() -> {
            AccessibilityNodeInfo button = control("Применить");
            return button != null && button.isEnabled() ? button : null;
        });
        clickText("Сравнить");
        waitFor("original look",() -> text("Сейчас показана действующая тема"));
        clickText("вернуть эскиз");
        tap(center(waitFor("undo draft",() -> described("Отменить правку"))));
        waitFor("undo restored original",() -> {
            AccessibilityNodeInfo button = control("Применить");
            return button != null && !button.isEnabled() ? button : null;
        });
        tap(center(waitFor("redo draft",() -> described("Вернуть правку"))));
        clickText("Применить");
        waitFor("theme library after applying",() -> text("Neki 111"));
        clickText("Neki 111");
        waitFor("restored saved theme",() -> described("Текущая тема"));
        Bundle data = new Bundle();
        data.putString("stream","Neki: color preview and saved theme verified\n");
        sendStatus(0,data);
    }

    private void settings() {
        ui.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK);
        SystemClock.sleep(600);
        launch();
        clickText("Нажатия");
        waitFor("interactive preview",() -> text("Нажмите любую букву"));
        checkMotion(true);
        tap(center(waitFor("motion switch",() -> control("Проваливание клавиш"))));
        checkMotion(false);
        tap(center(waitFor("undo",() -> described("Отменить изменение"))));
        checkMotion(true);
        SystemClock.sleep(550);
        tap(center(waitFor("redo",() -> described("Повторить изменение"))));
        checkMotion(false);
        SystemClock.sleep(550);
        ui.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK);
        waitFor("home",() -> text("Моя клавиатура"));
        clickText("Нажатия");
        checkMotion(false);
        clickText("Проваливание клавиш");
        checkMotion(true);
        clickText("Частицы при нажатии");
        waitFor("particle controls",() -> text("Звёзды"));
        clickText("Конфетти");
        waitFor("confetti selection",() -> {
            AccessibilityNodeInfo chip = control("Конфетти");
            return chip != null && (chip.isChecked() || chip.isSelected()) ? chip : null;
        });
    }
}
