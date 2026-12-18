package com.ansub.tvhome;

import android.content.Context;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.Choreographer;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.DecimalFormat;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

// The market board on the home screen: a scrolling strip of world indices and a Nifty 50 grid, one
// equal box per stock in index-weight order, coloured by the day's change. Refreshed every 5 minutes
// while Home is in front (every 5 minutes unless changed in Settings). Each box has a diamond along its bottom: where today's price sits
// between its 52-week low (left) and high (right). A 24-hour clock (seconds optional) sits top right.
//
// ponytail: all the sources are the websites' own data, not published APIs. NSE's index-tracker page
// calls the JSON endpoints below; Groww's global-indices page embeds its quotes in __NEXT_DATA__;
// Moneycontrol's Brent page and CNBC's quote pages load Brent and USD/INR from the feeds below. If a site changes, those quotes stop updating (their open dots go grey) until this is fixed.
final class MarketBoard {
    private static final String NSE = "https://www.nseindia.in/api/NextApi/apiClient";
    private static final String GROWW = "https://groww.in/indices/global-indices";
    // Dhan's Nifty 50 table (dhan.co/nifty-stocks-list/nifty-50) loads from this: all 50 in one call,
    // with 52-week high and low, which NSE's constituents list doesn't have. No weights, so the grid
    // keeps NSE's order. ponytail: unofficial, like the others.
    private static final String DHAN = "https://ow-scanx-analytics.dhan.co/customscan/fetchdt";
    private static final String DHAN_QUERY = "{\"data\":{\"sort\":\"Mcap\",\"sorder\":\"desc\",\"count\":50,\"pgno\":1,"
            + "\"params\":[{\"field\":\"idxlist.Indexid\",\"op\":\"\",\"val\":\"13\"},"
            + "{\"field\":\"Exch\",\"op\":\"\",\"val\":\"NSE\"},{\"field\":\"OgInst\",\"op\":\"\",\"val\":\"ES\"}],"
            + "\"fields\":[\"Sym\",\"Ltp\",\"PPerchange\",\"High\",\"Low\",\"High1Yr\",\"Low1Yr\",\"LastTradeTime\"]}}";
    // Moneycontrol: each stock's page (e.g. moneycontrol.com/india/stockpricequote/.../SPI) loads its
    // price from MC_PRICE + its id, live, with the 52-week high and low. One call per stock, so each
    // box is updated as its answer comes in rather than waiting for all 50. The ids (SPI for
    // SUNPHARMA) are below, as listed on Moneycontrol's Nifty 50 gainers and losers pages in Dec 2026;
    // a stock that joins the index later is looked up with MC_SEARCH. (www.moneycontrol.com itself
    // refuses after a few quick requests, so the app doesn't read those pages; the feeds don't.)
    // ponytail: unofficial, like the others.
    private static final String MC_PRICE = "https://priceapi.moneycontrol.com/pricefeed/nse/equitycash/";
    private static final String MC_INDEX = "https://priceapi.moneycontrol.com/pricefeed/notapplicable/inidicesindia/";
    // USD/INR as traded in India, from CNBC or else Moneycontrol: both stop at the 15:30 close. After
    // that, x-rates.com's mid-market rate (xe's sister site), which moves until the weekend. Its page
    // has only the rate, so the day's change is worked out against Moneycontrol's last close.
    // ponytail: unofficial, like the others.
    private static final String XRATES = "https://www.x-rates.com/calculator/?from=USD&to=INR&amount=1";
    private static final long XRATES_EVERY = 60 * 1000; // its page is cached for a minute anyway
    private static final String MC_USDINR = "https://priceapi.moneycontrol.com/pricefeed/notapplicable/currencyspot/%24%24%3BUSDINR";
    // Brent's front month ($ a barrel), as moneycontrol.com/commodity/brent-crude-price?symbol=CO1:COM loads it.
    private static final String MC_BRENT = "https://priceapi.moneycontrol.com/pricefeed/usMarket/commodity/CO1:COM";
    // CNBC: ICE Brent's front month ($ a barrel) and USD/INR, in one call. ponytail: unofficial, like the others.
    private static final String CNBC = "https://quote.cnbc.com/quote-html-webservice/restQuote/symbolType/symbol"
            + "?symbols=%40LCO.1%7CINR%3D&requestMethod=itv&noform=1&partnerId=2&fund=1&exthrs=1&output=json&events=1";
    private static final String MC_SEARCH = "https://api.moneycontrol.com/mcapi/v1/stock/search?query=";
    private static final String MC_IDS = "ADANIENT:AE01,ADANIPORTS:MPS,APOLLOHOSP:AHE,ASIANPAINT:API,AXISBANK:UTI10,"
            + "BAJAJ-AUTO:BA06,BAJAJFINSV:BF04,BAJFINANCE:BAF,BEL:BE03,BHARTIARTL:BTV,BSE:B03,CIPLA:C,COALINDIA:CI29,"
            + "DRREDDY:DRL,EICHERMOT:EM,ETERNAL:Z01,GRASIM:GI01,HCLTECH:HCL02,HDFCBANK:HDF01,HDFCLIFE:HSL01,"
            + "HINDALCO:H,HINDUNILVR:HL,ICICIBANK:ICI02,INDIGO:IA05,INFY:IT,ITC:ITC,JIOFIN:JFS,JSWSTEEL:JVS,"
            + "KOTAKBANK:KMF,LT:LT,M&M:MM,MARUTI:MU01,MAXHEALTH:MHI,NESTLEIND:NI,NTPC:NTP,ONGC:ONG,POWERGRID:PGC,"
            + "RELIANCE:RI,SBILIFE:SLI03,SBIN:SBI,SHRIRAMFIN:STF,SUNPHARMA:SPI,TATACONSUM:TT,TATASTEEL:TIS,TCS:TCS,"
            + "TECHM:TM4,TITAN:TI01,TMPV:TEL,TRENT:L,ULTRACEMCO:UTC";
    private static final int MC_THREADS = 6; // calls in flight at once
    // Settings > Market board: a label and its choices; the saved value is the choice's index.
    // "Prices from" picks the grid's first source, the others are its backups. "Update style" is how
    // a box shows its price moved: Bloomberg flashes the price and change; Robinhood rolls the digits
    // that changed, like an odometer; Trading terminal highlights just the digits that changed; None
    // just shows the new number. "Stock decimals" shows the grid's prices to the paisa (the strip
    // always has two decimals). "Keep TV awake" stops the screensaver and sleep while Home is in
    // front (off by default: a still picture left for hours can burn into an OLED screen).
    static final String[][] SETTINGS = {
        {"52-week marker", "On", "Off"},
        {"Refresh every", "15 sec", "30 sec", "1 min", "2 min", "5 min", "10 min", "15 min"},
        {"Colour cap", "±2%", "±3%", "±5%"},
        {"Prices from", "NSE", "Dhan", "Moneycontrol"},
        {"Update style", "Bloomberg", "Robinhood", "Trading terminal", "None"},
        {"Clock", "HH:mm:ss", "HH:mm"},
        {"Stock decimals", "Off", "On"},
        {"Keep TV awake", "Off", "On"},
    };
    private static final String[] SETTING_KEYS = {"board_marker", "board_refresh_2", "board_cap", "board_source", "board_style", "board_clock", "board_decimals", "board_awake"};
    // "board_refresh" held an index into {1, 2, 5, 10, 15} minutes; "board_refresh_2" has 15 and 30
    // seconds in front, so an old choice moves up by two.
    private static final String OLD_REFRESH = "board_refresh";
    private static final int[] DEFAULTS = {0, 4, 1, 2, 0, 0, 0, 0};
    private static final int[] REFRESH_SEC = {15, 30, 60, 120, 300, 600, 900};
    private static final double[] CAPS = {2, 3, 5};
    // NSE drops connections that don't look like a browser.
    private static final String UA = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/130 Safari/537.36";
    private static final long RETRY = 30 * 1000; // retry sooner when nothing came back
    private static final long OPEN_AGE = 20 * 60 * 1000; // a quote newer than this means its market is open
    // NSE's trading days and hours (holidays/holidays.json in this repo, kept current by its GitHub
    // Action). Outside them NSE isn't asked: its numbers can't change. Downloaded once a day.
    private static final String HOLIDAYS_URL =
            "https://raw.githubusercontent.com/prem911/tv-detox/main/holidays/holidays.json";
    private static final int NSE_EARLY = 15, NSE_LATE = 15; // minutes polled before the open and after the close

    // Strip, east to west: flag, label, source ("nse:" or "bse:" index, "gift", "cnbc", or Groww's
    // name), futures?
    private static final String[][] STRIP = {
        {"🇯🇵", "NIKKEI 225", "NIKKEI", ""}, {"🇰🇷", "KOSPI", "KOSPI", ""}, {"🇭🇰", "HANG SENG", "HANG SENG", ""},
        {"🇮🇳", "GIFT NIFTY", "gift", "fut"}, {"🇮🇳", "NIFTY 50", "nse:NIFTY 50", ""},
        {"🇮🇳", "SENSEX", "bse:SENSEX", ""}, {"🇮🇳", "NIFTY BANK", "nse:NIFTY BANK", ""},
        {"💱", "USD/INR", "cnbc", ""}, {"🇩🇪", "DAX", "DAX", ""}, {"🇫🇷", "CAC 40", "CAC", ""},
        {"🇬🇧", "FTSE 100", "FTSE 100", ""}, {"🛢", "BRENT $", "cnbc", "fut"}, {"🇺🇸", "DOW FUT", "Dow Futures", "fut"},
        {"🇺🇸", "DOW JONES", "Dow", ""}, {"🇺🇸", "S&P 500", "S&P", ""},
    };
    private static final int COLS = 10;
    // Layout, designed at 1920x1080 like the rest of the page.
    static final int STRIP_TOP = 116, STRIP_H = 84, GRID_TOP = 212, BOTTOM = 1080;
    private static final int CARD_W = 300, CARD_GAP = 16, SPEED = 40; // SPEED: strip scroll, px per second

    static final class Quote { double value, pct; long time; }
    // dayHigh and dayLow: today's range, 0 if the source doesn't give it (NSE's list).
    static final class Stock { String symbol; double weight, price, pct, high52, low52, dayHigh, dayLow; }

    private final Context ctx;
    private final float scale;
    private final Typeface regular, semibold;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final FrameLayout grid;
    final android.widget.TextClock clock;
    // Each strip label has two cards: the strip holds two copies of itself so it loops without a gap.
    private final Map<String, List<View>> cards = new HashMap<>();
    private final Map<String, Quote> quotes = new HashMap<>();
    // The strip and the flash are moved frame by frame here, not with Android's animators: those
    // stop dead when the TV has animations off in Developer options (the HiSmartTV A4 ships so).
    private final Choreographer.FrameCallback scroll;
    private long nextFetch, lastFetch, lastFrame;
    private float offset; // how far the strip has scrolled
    private boolean running, fetching;
    private volatile boolean haveNifty; // fetched NSE at least once since Home started
    private final Map<String, double[]> years = new HashMap<>(); // symbol -> 52-week {high, low}, from Dhan
    private final Map<String, Double> weights = new HashMap<>(); // symbol -> index weight, from NSE
    private volatile long yearsAt, weightsAt; // when the 52-week numbers and the weights were last fetched
    private final Map<String, Double> lastPrice = new HashMap<>(); // to flash the boxes that moved
    private final Map<String, Double> lastPct = new HashMap<>();
    private final Map<String, Double> lastQuote = new HashMap<>(); // strip label -> last value shown
    private static final int STRIP_VALUE = 0xB0FFFFFF; // a strip card's value, grey under its change
    // Moneycontrol's id for each NSE symbol: MC_IDS, and any found since (saved).
    private final Map<String, String> mcIds = new java.util.concurrent.ConcurrentHashMap<>();
    private volatile Quote xratesQuote; // USD/INR after India's close, and when it was fetched
    private volatile long xratesAt;
    private volatile long mcSearchedAt; // a stock without an id is searched for at most once a day
    private volatile long filledAt; // when the whole grid was last fetched in one go
    // The grid's boxes by symbol, so one stock can be redrawn without the rest.
    private final Map<String, Cell> cells = new HashMap<>();
    private static final class Cell {
        FrameLayout row; LinearLayout box; TextView name; TickText price, pct; View diamond; int x, y, w, h;
        FrameLayout badge; // a pill in the top corner with "52W HIGH" or "52W LOW" blinking in it: see showRecord()
        TextView badgeText;
        int gy; // the box's top within the grid (y is within its row)
    }
    // Boxes showing a 52-week record label, and the layer the labels blink on. See showRecord().
    private final List<Cell> records = new ArrayList<>();
    private FrameLayout badges; // over the rows, with no GPU layer of its own
    private static final long BLINK_NS = 1_500_000_000L; // one blink: shown, faded out, back
    private volatile List<Stock> shown;
    // Testing only (install with --ez demo true): no network, about a dozen random prices move every 30s,
    // and the first box is marked as a 52-week high, the last as a low.
    private boolean demo;

    int setting(int i) {
        return ctx.getSharedPreferences(MainActivity.PREFS, 0).getInt(SETTING_KEYS[i], DEFAULTS[i]);
    }

    private long refresh() { return REFRESH_SEC[setting(1)] * 1000L; }

    // A fixed width (digits are all one width): a clock that sizes itself to its text makes Android
    // lay out the whole screen again every time it ticks, every second with seconds on.
    private void showClockFormat() {
        String f = setting(5) == 0 ? "HH:mm:ss" : "HH:mm";
        clock.setFormat12Hour(f);
        clock.setFormat24Hour(f);
        android.view.ViewGroup.LayoutParams lp = clock.getLayoutParams();
        if (lp == null) return;
        lp.width = (int) Math.ceil(clock.getPaint().measureText(f.replaceAll("[Hms]", "0"))) + px(2);
        clock.requestLayout();
    }

    // Saves a setting and shows it at once: the grid redrawn, the next refresh moved, or a fetch
    // from the newly chosen source.
    void set(int i, int choice) {
        ctx.getSharedPreferences(MainActivity.PREFS, 0).edit().putInt(SETTING_KEYS[i], choice).apply();
        if (i == 1) nextFetch = Math.min(nextFetch, lastFetch + refresh());
        else if (i == 5) showClockFormat();
        else if (i == 3) nextFetch = System.currentTimeMillis();
        else if (i == 7) keepAwake();
        else if (shown != null) showGrid(shown);
    }

    // A window flag, so no permission: it holds only while Home's window is showing, and lets go as
    // soon as an app opens. A TV's own power-off timer can still turn it off.
    private void keepAwake() {
        if (!(ctx instanceof android.app.Activity)) return;
        android.view.Window w = ((android.app.Activity) ctx).getWindow();
        if (setting(7) == 1) w.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else w.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    void setDemo(boolean on) {
        demo = on;
        nextFetch = System.currentTimeMillis() + (on ? 30 * 1000 : 0); // off: real numbers right away
    }
    private volatile String nseFrom, nseUntil;
    private volatile Map<String, String> nseDays;

    MarketBoard(Context ctx, FrameLayout root, float scale, Typeface regular, Typeface semibold) {
        this.ctx = ctx;
        this.scale = scale;
        this.regular = regular;
        this.semibold = semibold;
        int width = ctx.getResources().getDisplayMetrics().widthPixels;

        FrameLayout strip = new FrameLayout(ctx);
        final LinearLayout row = new LinearLayout(ctx);
        row.setPadding(px(48), 0, 0, 0);
        for (int copy = 0; copy < 2; copy++)
            for (String[] s : STRIP) {
                View card = card(s[0] + " " + s[1], !s[3].isEmpty());
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(px(CARD_W), px(STRIP_H));
                lp.rightMargin = px(CARD_GAP);
                row.addView(card, lp);
                List<View> l = cards.get(s[1]);
                if (l == null) cards.put(s[1], l = new ArrayList<>());
                l.add(card);
            }
        int loop = STRIP.length * px(CARD_W + CARD_GAP);
        // Its full width, not the screen's: cards past the edge must be laid out to scroll in.
        strip.addView(row, new FrameLayout.LayoutParams(px(48) + 2 * loop, -1));
        root.addView(strip, at(0, px(STRIP_TOP), width, px(STRIP_H)));
        final float speed = px(SPEED) / 1e9f; // px per nanosecond
        scroll = new Choreographer.FrameCallback() {
            @Override public void doFrame(long now) {
                if (lastFrame != 0) offset = (offset + (now - lastFrame) * speed) % loop;
                lastFrame = now;
                row.setTranslationX(-offset);
                if (!records.isEmpty()) blink(now);
                if (running) Choreographer.getInstance().postFrameCallback(this);
            }
        };

        grid = new FrameLayout(ctx);
        // No background: the gaps between boxes show the wallpaper.
        // Each row of boxes is drawn once into a GPU layer and reused every frame while the strip
        // moves (a layer per row costs the GPU far less than one per box). Same for each strip card
        // (the strip is too wide for one layer). While a box animates its row gives up its layer:
        // see unlayered(). Prices arrive roughly in grid order, so usually only a row or two at once.
        root.addView(grid, at(0, px(GRID_TOP), width, px(BOTTOM - GRID_TOP)));

        clock = new android.widget.TextClock(ctx); // 24-hour, in the date's size and grey
        android.content.SharedPreferences prefs = ctx.getSharedPreferences(MainActivity.PREFS, 0);
        if (prefs.contains(OLD_REFRESH) && !prefs.contains(SETTING_KEYS[1]))
            prefs.edit().putInt(SETTING_KEYS[1], prefs.getInt(OLD_REFRESH, 2) + 2).remove(OLD_REFRESH).apply();
        showClockFormat();
        clock.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(30));
        clock.setTextColor(0xA8FFFFFF);
        clock.setTypeface(regular);
        clock.setFontFeatureSettings("tnum");
        clock.setGravity(Gravity.END);
        FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
        cp.topMargin = px(44); // level with the date
        root.addView(clock, cp);
        showClockFormat(); // again, now it has layout params: the fixed width
        keepAwake();
        loadHolidays();
        for (String w : ctx.getSharedPreferences(MainActivity.PREFS, 0).getString("board_weights", "").split(","))
            if (w.indexOf(':') > 0)
                weights.put(w.substring(0, w.lastIndexOf(':')), Double.parseDouble(w.substring(w.lastIndexOf(':') + 1)));
        for (String w : (MC_IDS + "," + ctx.getSharedPreferences(MainActivity.PREFS, 0).getString("board_mc_ids", "")).split(","))
            if (w.indexOf(':') > 0) mcIds.put(w.substring(0, w.lastIndexOf(':')), w.substring(w.lastIndexOf(':') + 1));
    }

    // Home came to the front: catch up if a refresh is due, and start the clock and the strip.
    void start() {
        running = true;
        if (System.currentTimeMillis() >= nextFetch) fetch();
        tick.run();
        lastFrame = 0; // carry on from where it stopped
        Choreographer.getInstance().removeFrameCallback(scroll);
        Choreographer.getInstance().postFrameCallback(scroll);
    }

    // An app or Settings is in front: no fetching, no animating.
    void stop() {
        running = false;
        ui.removeCallbacks(tick);
        Choreographer.getInstance().removeFrameCallback(scroll);
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            long left = nextFetch - System.currentTimeMillis();
            if (left <= 0 && !fetching) fetch();
            if (running) ui.postDelayed(this, 1000);
        }
    };

    private void fetch() {
        if (demo && shown != null) {
            nextFetch = System.currentTimeMillis() + 30 * 1000;
            showGrid(jiggle(shown));
            return;
        }
        fetching = true;
        lastFetch = System.currentTimeMillis();
        nextFetch = lastFetch + refresh();
        new Thread(() -> {
            // Below the screen's threads: the 4-core TV otherwise drops frames while this parses.
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
            // Each source on its own, so one failing keeps the others (and its last good numbers).
            final Map<String, Quote> got = new HashMap<>();
            List<Stock> stocks = null;
            boolean streamed = false;
            refreshHolidays();
            // NSE only while it trades, plus once at the start so a holiday still shows the last close.
            if (!haveNifty || nseLive(nseFrom, nseUntil, nseDays, System.currentTimeMillis())) {
                List<Stock> now = shown;
                // Moneycontrol after the day's first fill: box by box, each shown as it arrives. The
                // full fill picks up NSE's latest weights, and so any change to the index's stocks.
                if (setting(3) == 2 && now != null && System.currentTimeMillis() - filledAt < 24L * 60 * 60 * 1000)
                    streamed = stream(now) > now.size() / 2;
                if (!streamed) stocks = prices(); // the whole grid at once
                // Nifty 50 and Nifty Bank: Moneycontrol and NSE, in the order "Prices from" puts them,
                // then Dhan, about 15 minutes behind. Sensex (BSE's, so not on NSE): Moneycontrol, then
                // Dhan. BSE trades the same days and hours as NSE.
                boolean mcFirst = setting(3) == 2;
                for (int pass = 0; pass < 2; pass++)
                    for (String[] s : STRIP) {
                        boolean bse = s[2].startsWith("bse:");
                        if (!(s[2].startsWith("nse:") || bse && pass == 0) || got.containsKey(s[1])) continue;
                        final String name = s[2].substring(4);
                        try { got.put(s[1], bse || (pass == 0) == mcFirst ? mcIndex(s[1]) : nse(() -> nseIndex(name))); } catch (Exception ignored) {}
                    }
                boolean missing = false;
                for (String[] s : STRIP) if (indian(s) && !got.containsKey(s[1])) missing = true;
                if (missing) try {
                    Map<String, Quote> d = dhanIndices();
                    for (String[] s : STRIP)
                        if (indian(s) && !got.containsKey(s[1]) && d.containsKey(s[1])) got.put(s[1], d.get(s[1]));
                } catch (Exception ignored) {}
            }
            try { got.put("GIFT NIFTY", nse(MarketBoard::gift)); } catch (Exception ignored) {}
            try { got.put("BRENT $", mcBrent()); } catch (Exception ignored) {}
            try { // USD/INR, and Brent if Moneycontrol's failed
                for (Map.Entry<String, Quote> e : cnbc().entrySet())
                    if (!got.containsKey(e.getKey())) got.put(e.getKey(), e.getValue());
            } catch (Exception ignored) {}
            if (!got.containsKey("USD/INR")) try { got.put("USD/INR", mcQuote(MC_USDINR)); } catch (Exception ignored) {}
            Quote inr = got.get("USD/INR");
            if (inr == null || System.currentTimeMillis() - inr.time > OPEN_AGE) { // India's market has closed
                if (System.currentTimeMillis() - xratesAt > XRATES_EVERY) try {
                    xratesQuote = xrates();
                    xratesAt = System.currentTimeMillis();
                } catch (Exception ignored) {}
                if (xratesQuote != null && (inr == null || xratesQuote.time > inr.time)) got.put("USD/INR", xratesQuote);
            }
            try {
                Map<String, Quote> world = groww();
                for (String[] s : STRIP) if (world.containsKey(s[2])) got.put(s[1], world.get(s[2]));
                // NSE's GIFT Nifty failed: Groww's, from the same page as the world indices.
                if (!got.containsKey("GIFT NIFTY") && world.containsKey("GIFT NIFTY")) got.put("GIFT NIFTY", world.get("GIFT NIFTY"));
            } catch (Exception ignored) {}
            if (stocks == null && shown != null && System.currentTimeMillis() - yearsAt > 24L * 60 * 60 * 1000)
                stocks = new ArrayList<>(shown); // market closed: still refresh the 52-week numbers daily
            if (stocks != null) stocks = merge(stocks);
            final List<Stock> st = stocks;
            final boolean any = streamed;
            ui.post(() -> {
                fetching = false;
                if (st == null && !any && got.isEmpty()) nextFetch = System.currentTimeMillis() + Math.min(RETRY, refresh());
                quotes.putAll(got);
                showStrip();
                if (st != null) {
                    haveNifty = true;
                    filledAt = System.currentTimeMillis();
                    showGrid(st);
                }
            });
        }).start();
    }

    // ---- Trading hours ----

    // Should NSE be asked now? Not on holidays and weekends, nor outside the session (with a margin
    // either side). Without a calendar for today (not downloaded yet, or past its end), yes.
    static boolean nseLive(String from, String until, Map<String, String> days, long now) {
        Calendar c = Calendar.getInstance(TimeZone.getTimeZone("Asia/Kolkata"), Locale.US);
        c.setTimeInMillis(now);
        String day = String.format(Locale.US, "%04d-%02d-%02d", c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1,
                c.get(Calendar.DAY_OF_MONTH));
        if (days == null || day.compareTo(from) < 0 || day.compareTo(until) > 0) return true;
        String v = days.get(day);
        if (v == null) return false; // a holiday or weekend
        int m = c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE);
        for (String part : v.split(",")) { // "0915-1530", or several for markets with a lunch break
            int open = Integer.parseInt(part.substring(0, 2)) * 60 + Integer.parseInt(part.substring(2, 4));
            int close = Integer.parseInt(part.substring(5, 7)) * 60 + Integer.parseInt(part.substring(7, 9));
            if (m >= open - NSE_EARLY && m <= close + NSE_LATE) return true;
        }
        return false;
    }

    private File holidaysFile() { return new File(ctx.getFilesDir(), "holidays.json"); }

    private void loadHolidays() {
        try (InputStream in = new FileInputStream(holidaysFile())) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
            JSONObject nse = new JSONObject(out.toString("UTF-8")).getJSONObject("markets").getJSONObject("NSE");
            JSONObject d = nse.getJSONObject("days");
            Map<String, String> days = new HashMap<>();
            for (java.util.Iterator<String> it = d.keys(); it.hasNext(); ) {
                String k = it.next();
                days.put(k, d.getString(k));
            }
            nseFrom = nse.getString("from");
            nseUntil = nse.getString("until");
            nseDays = days;
        } catch (Exception ignored) {} // not downloaded yet, or unreadable: NSE is polled all the time
    }

    // On the fetch thread: download a fresh calendar once a day, keeping the last good one on failure.
    private void refreshHolidays() {
        File f = holidaysFile();
        if (System.currentTimeMillis() - f.lastModified() < 24L * 60 * 60 * 1000) return;
        try {
            String body = get(HOLIDAYS_URL);
            new JSONObject(body).getJSONObject("markets").getJSONObject("NSE"); // only keep a good file
            File tmp = new File(ctx.getFilesDir(), "holidays.json.tmp");
            try (FileOutputStream out = new FileOutputStream(tmp)) { out.write(body.getBytes("UTF-8")); }
            if (tmp.renameTo(f)) loadHolidays();
        } catch (Exception ignored) {} // offline or GitHub down: tried again at the next refresh
    }

    // ---- Sources ----

    // After NSE refuses or fails, it's left alone for an hour and the backups are used, rather than
    // asking it four times every refresh (which may be what keeps a block in place).
    private static final long NSE_REST = 60 * 60 * 1000;
    private volatile long nseRestUntil;

    private <T> T nse(java.util.concurrent.Callable<T> call) throws Exception {
        if (System.currentTimeMillis() < nseRestUntil) throw new Exception("NSE resting");
        try {
            return call.call();
        } catch (Exception e) {
            nseRestUntil = System.currentTimeMillis() + NSE_REST;
            throw e;
        }
    }

    // On the fetch thread: the whole grid's prices from the primary source, the others as backups.
    private List<Stock> prices() {
        int first = setting(3);
        int[] order = first == 2 ? new int[] {2, 0, 1} : first == 1 ? new int[] {1, 0, 2} : new int[] {0, 2, 1};
        for (int src : order) {
            try {
                if (src == 0) return keepWeights(nse(MarketBoard::nifty));
                if (src == 1) return keepYears(dhan());
                return keepYears(moneycontrolAll());
            } catch (Exception ignored) {}
        }
        return null;
    }

    // ---- Moneycontrol ----

    // On the fetch thread: an id for any Nifty stock without one (it joined the index after MC_IDS
    // was written), searched for at most once a day.
    private void refreshMcIds() {
        if (System.currentTimeMillis() - mcSearchedAt < 24L * 60 * 60 * 1000) return;
        java.util.Set<String> want = new java.util.HashSet<>(weights.keySet());
        List<Stock> now = shown;
        if (now != null) for (Stock s : now) want.add(s.symbol);
        boolean found = false;
        for (String sym : want)
            if (!mcIds.containsKey(sym)) try { mcIds.put(sym, mcSearch(sym)); found = true; } catch (Exception ignored) {}
        mcSearchedAt = System.currentTimeMillis();
        if (!found) return;
        StringBuilder saved = new StringBuilder();
        for (Map.Entry<String, String> e : mcIds.entrySet()) saved.append(e.getKey()).append(':').append(e.getValue()).append(',');
        ctx.getSharedPreferences(MainActivity.PREFS, 0).edit().putString("board_mc_ids", saved.toString()).apply();
    }

    // The search matches names loosely, so each of the first few results is tried until the price
    // feed says it's this NSE symbol.
    static String mcSearch(String symbol) throws Exception {
        JSONArray a = new JSONObject(get(MC_SEARCH + java.net.URLEncoder.encode(symbol, "UTF-8"))).getJSONArray("data");
        for (int i = 0; i < Math.min(a.length(), 5); i++) {
            String id = a.getJSONObject(i).getString("id");
            try { moneycontrol(symbol, id); return id; } catch (Exception ignored) {}
        }
        throw new Exception("not found: " + symbol);
    }

    static Stock moneycontrol(String symbol, String id) throws Exception {
        JSONObject o = new JSONObject(get(MC_PRICE + id)).getJSONObject("data");
        String nse = o.optString("NSEID");
        if (!nse.isEmpty() && !nse.equals(symbol)) throw new Exception(id + " is " + nse + ", not " + symbol);
        Stock s = new Stock();
        s.symbol = symbol;
        s.price = o.getDouble("pricecurrent");
        s.pct = o.getDouble("pricepercentchange");
        s.high52 = o.optDouble("52H", 0);
        s.low52 = o.optDouble("52L", 0);
        s.dayHigh = o.optDouble("HP", 0);
        s.dayLow = o.optDouble("LP", 0);
        s.weight = o.optDouble("MKTCAP", 0); // market cap: the order until NSE's weights are known
        return s;
    }

    // An Indian index the strip takes from Moneycontrol or Dhan: "nse:" or "bse:".
    private static boolean indian(String[] s) { return s[2].startsWith("nse:") || s[2].startsWith("bse:"); }

    // Nifty 50, Nifty Bank and Sensex, by strip label.
    static Quote mcIndex(String label) throws Exception {
        String id = label.equals("NIFTY 50") ? "in%3BNSX" : label.equals("SENSEX") ? "in%3BSEN" : "in%3Bnbx";
        return mcQuote(MC_INDEX + id);
    }

    // Moneycontrol's price feed for an index or currency.
    static Quote mcQuote(String url) throws Exception {
        JSONObject o = new JSONObject(get(url)).getJSONObject("data");
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US); // India time
        f.setTimeZone(TimeZone.getTimeZone("Asia/Kolkata"));
        return quote(o.getDouble("pricecurrent"), o.getDouble("pricepercentchange"), f.parse(o.getString("lastupd")).getTime());
    }

    interface Got { void stock(Stock s); }

    // Asks for each symbol, MC_THREADS at a time, calling done with each answer as it comes in.
    // Returns how many came back.
    private int eachMc(List<String> symbols, final Got done) {
        refreshMcIds();
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(MC_THREADS);
        final java.util.concurrent.atomic.AtomicInteger n = new java.util.concurrent.atomic.AtomicInteger();
        for (final String sym : symbols) {
            final String id = mcIds.get(sym);
            if (id != null) pool.execute(() -> {
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
                try { done.stock(moneycontrol(sym, id)); n.incrementAndGet(); } catch (Exception ignored) {}
            });
        }
        pool.shutdown();
        try { pool.awaitTermination(2, java.util.concurrent.TimeUnit.MINUTES); } catch (InterruptedException ignored) {}
        pool.shutdownNow();
        return n.get();
    }

    // The whole grid, for the first fill: NSE's constituents if known, else MC_IDS. A stock
    // Moneycontrol didn't answer for comes from Dhan.
    private List<Stock> moneycontrolAll() throws Exception {
        List<String> symbols = new ArrayList<>();
        if (!weights.isEmpty()) symbols.addAll(weights.keySet());
        else for (String w : MC_IDS.split(",")) symbols.add(w.substring(0, w.lastIndexOf(':')));
        final List<Stock> out = java.util.Collections.synchronizedList(new ArrayList<Stock>());
        eachMc(symbols, out::add);
        if (out.size() < symbols.size() / 2) throw new Exception("Moneycontrol: " + out.size() + " of " + symbols.size());
        java.util.Set<String> have = new java.util.HashSet<>();
        for (Stock s : out) have.add(s.symbol);
        if (have.size() < 50) try {
            for (Stock s : dhan()) if (have.add(s.symbol) && (weights.isEmpty() || weights.containsKey(s.symbol))) out.add(s);
        } catch (Exception ignored) {}
        java.util.Collections.sort(out, (x, y) -> Double.compare(y.weight, x.weight));
        return new ArrayList<>(out);
    }

    // After the first fill: each shown stock asked for again and its box redrawn as soon as it answers.
    private int stream(List<Stock> now) {
        List<String> symbols = new ArrayList<>();
        for (Stock s : now) symbols.add(s.symbol);
        int n = eachMc(symbols, s -> {
            synchronized (years) { if (s.high52 > 0) years.put(s.symbol, new double[] {s.high52, s.low52}); }
            ui.post(() -> showStock(s));
        });
        if (n == symbols.size()) yearsAt = System.currentTimeMillis();
        return n;
    }

    // NSE's index weights, the grid's order. Saved, so a start-up where NSE fails keeps the order.
    private List<Stock> keepWeights(List<Stock> l) {
        StringBuilder saved = new StringBuilder();
        for (Stock s : l) {
            weights.put(s.symbol, s.weight);
            saved.append(s.symbol).append(':').append(s.weight).append(',');
        }
        ctx.getSharedPreferences(MainActivity.PREFS, 0).edit().putString("board_weights", saved.toString()).apply();
        weightsAt = System.currentTimeMillis();
        return l;
    }

    private List<Stock> keepYears(List<Stock> l) {
        for (Stock s : l) years.put(s.symbol, new double[] {s.high52, s.low52});
        yearsAt = System.currentTimeMillis();
        return l;
    }

    // On the fetch thread: add the 52-week numbers and NSE's weight order (each refetched daily,
    // whichever source gives the prices).
    private List<Stock> merge(List<Stock> l) {
        if (System.currentTimeMillis() - weightsAt > 24L * 60 * 60 * 1000)
            try { keepWeights(nse(MarketBoard::nifty)); } catch (Exception ignored) {}
        if (System.currentTimeMillis() - yearsAt > 24L * 60 * 60 * 1000)
            try { keepYears(dhan()); } catch (Exception ignored) {}
        List<Stock> out = new ArrayList<>();
        for (Stock o : l) {
            Stock s = copy(o);
            double[] y = years.get(s.symbol);
            if (y != null) { s.high52 = Math.max(y[0], s.price); s.low52 = Math.min(y[1], s.price); }
            widen(s);
            Double w = weights.get(s.symbol);
            if (w != null) s.weight = w;
            out.add(s);
        }
        if (!weights.isEmpty()) java.util.Collections.sort(out, (x, y) -> Double.compare(y.weight, x.weight));
        return out;
    }

    private static JSONArray dhanPost(String query) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(DHAN).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(15000);
        c.setRequestProperty("User-Agent", UA);
        c.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
        c.setDoOutput(true);
        try {
            c.getOutputStream().write(query.getBytes("UTF-8"));
            return new JSONObject(read(c.getInputStream())).getJSONArray("data");
        } finally {
            c.disconnect();
        }
    }

    // Nifty 50 (Dhan's id 13), Nifty Bank (25) and Sensex (51), by strip label, for when NSE fails.
    static Map<String, Quote> dhanIndices() throws Exception {
        JSONArray a = dhanPost("{\"data\":{\"sort\":\"Sid\",\"sorder\":\"asc\",\"count\":5,\"pgno\":1,"
                + "\"params\":[{\"field\":\"Sid\",\"op\":\"\",\"val\":\"13,25,51\"},{\"field\":\"Exch\",\"op\":\"\",\"val\":\"IDX\"}],"
                + "\"fields\":[\"Sid\",\"Ltp\",\"PPerchange\",\"LastTradeTime\"]}}");
        SimpleDateFormat f = new SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.US); // "04/12/2026 11:08:21", India time
        f.setTimeZone(TimeZone.getTimeZone("Asia/Kolkata"));
        Map<String, Quote> out = new HashMap<>();
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.getJSONObject(i);
            int sid = o.getInt("Sid");
            if (sid != 13 && sid != 25 && sid != 51) continue;
            out.put(sid == 13 ? "NIFTY 50" : sid == 25 ? "NIFTY BANK" : "SENSEX",
                    quote(o.getDouble("Ltp"), o.getDouble("PPerchange"), f.parse(o.getString("LastTradeTime")).getTime()));
        }
        return out;
    }

    static List<Stock> dhan() throws Exception {
        JSONArray a = dhanPost(DHAN_QUERY);
        List<Stock> out = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) { // already in market-cap order, close to index weight
            JSONObject o = a.getJSONObject(i);
            Stock s = new Stock();
            s.symbol = o.getString("Sym");
            s.weight = a.length() - i;
            s.price = o.getDouble("Ltp");
            s.pct = o.getDouble("PPerchange");
            s.high52 = o.getDouble("High1Yr");
            s.low52 = o.getDouble("Low1Yr");
            s.dayHigh = o.optDouble("High", 0);
            s.dayLow = o.optDouble("Low", 0);
            out.add(s);
        }
        if (out.size() < 50) throw new Exception("short list: " + out.size());
        return out;
    }

    static List<Stock> nifty() throws Exception {
        JSONArray a = new JSONObject(get(NSE + "/indexTrackerApi?functionName=getConstituents&&index=NIFTY%2050&&noofrecords=0"))
                .getJSONArray("data");
        List<Stock> out = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.getJSONObject(i);
            Stock s = new Stock();
            s.symbol = o.getString("cmSymbol");
            s.weight = o.getDouble("weightage");
            s.price = o.getDouble("lasttradedPrice");
            s.pct = o.getDouble("pchange");
            out.add(s);
        }
        java.util.Collections.sort(out, (x, y) -> Double.compare(y.weight, x.weight));
        if (out.isEmpty()) throw new Exception("no constituents");
        return out;
    }

    static Quote nseIndex(String name) throws Exception {
        JSONObject o = new JSONObject(get(NSE + "/indexTrackerApi?functionName=getIndexData&&index="
                + name.replace(" ", "%20"))).getJSONArray("data").getJSONObject(0);
        return quote(o.getDouble("last"), o.getDouble("percChange"), nseTime(o.getString("timeVal")));
    }

    static Quote gift() throws Exception {
        JSONObject o = new JSONObject(get(NSE + "?functionName=getGiftNifty")).getJSONObject("data").getJSONObject("giftNifty");
        return quote(o.getDouble("lastprice"), o.getDouble("perchange"), nseTime(o.getString("timestmp")));
    }

    static Map<String, Quote> groww() throws Exception {
        Matcher m = Pattern.compile("<script id=\"__NEXT_DATA__\"[^>]*>(.*?)</script>", Pattern.DOTALL).matcher(get(GROWW));
        if (!m.find()) throw new Exception("no __NEXT_DATA__");
        JSONArray a = new JSONObject(m.group(1)).getJSONObject("props").getJSONObject("pageProps")
                .getJSONObject("data").getJSONArray("aggregatedGlobalInstrumentDto");
        Map<String, Quote> out = new HashMap<>();
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.getJSONObject(i), p = o.getJSONObject("livePriceDto");
            out.put(o.getJSONObject("instrumentDetailDto").getString("name").trim(),
                    quote(p.getDouble("value"), p.getDouble("dayChangePerc"), p.getLong("tsInMillis")));
        }
        return out;
    }

    static Quote mcBrent() throws Exception {
        JSONObject o = new JSONObject(get(MC_BRENT)).getJSONObject("data");
        return quote(Double.parseDouble(o.getString("current_price").replace(",", "")),
                Double.parseDouble(o.getString("percent_change").replace(",", "")), o.getLong("lastupd_epoch"));
    }

    // USD/INR from x-rates.com's converter: "1.00 USD = 92.28<span>2911</span> INR Dec 17, 2026 11:29 UTC".
    static Quote xrates() throws Exception {
        String s = get(XRATES);
        int i = s.indexOf("ccOutputTrail");
        if (i < 0) throw new Exception("x-rates: no rate");
        String t = s.substring(Math.max(0, i - 400), Math.min(s.length(), i + 800))
                .replaceAll("<[^>]+>", " ").replaceAll("\\s+", " ");
        Matcher m = Pattern.compile("1\\.00 USD = ([0-9.,]+) ?([0-9]*) INR (\\w+ \\d+, \\d{4} \\d+:\\d+) UTC").matcher(t);
        if (!m.find()) throw new Exception("x-rates: unreadable");
        double rate = Double.parseDouble((m.group(1) + m.group(2)).replace(",", ""));
        SimpleDateFormat f = new SimpleDateFormat("MMM d, yyyy HH:mm", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        long time = f.parse(m.group(3)).getTime();
        // The day's change, against India's last close before today: Moneycontrol's previous close
        // once today has traded, else its last price (before the open, or on a holiday).
        JSONObject o = new JSONObject(get(MC_USDINR)).getJSONObject("data");
        SimpleDateFormat day = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
        day.setTimeZone(TimeZone.getTimeZone("Asia/Kolkata"));
        boolean today = o.getString("lastupd").startsWith(day.format(new java.util.Date()));
        double base = o.getDouble(today ? "priceprevclose" : "pricecurrent");
        return quote(rate, (rate / base - 1) * 100, time);
    }

    // Brent and USD/INR, by strip label. A quote that doesn't parse is left out.
    static Map<String, Quote> cnbc() throws Exception {
        JSONArray a = new JSONObject(get(CNBC)).getJSONObject("FormattedQuoteResult").getJSONArray("FormattedQuote");
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSZ", Locale.US); // "2026-12-17T11:41:38.000+0100"
        Map<String, Quote> out = new HashMap<>();
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.getJSONObject(i);
            String sym = o.optString("symbol");
            String label = sym.equals("@LCO.1") ? "BRENT $" : sym.equals("INR=") ? "USD/INR" : null;
            if (label == null) continue;
            try {
                out.put(label, quote(Double.parseDouble(o.getString("last").replace(",", "")),
                        Double.parseDouble(o.getString("change_pct").replaceAll("[%+,]", "")),
                        f.parse(o.getString("last_time")).getTime()));
            } catch (Exception ignored) {}
        }
        if (out.isEmpty()) throw new Exception("CNBC: no quotes");
        return out;
    }

    private static Quote quote(double value, double pct, long time) {
        Quote q = new Quote();
        q.value = value;
        q.pct = pct;
        q.time = time;
        return q;
    }

    // "23-Nov-2026 15:30", India time.
    static long nseTime(String s) throws Exception {
        SimpleDateFormat f = new SimpleDateFormat("dd-MMM-yyyy HH:mm", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("Asia/Kolkata"));
        return f.parse(s).getTime();
    }

    private static String get(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(15000);
        c.setRequestProperty("User-Agent", UA);
        // No disconnect() after a good answer: the connection goes back to the pool, and the next call
        // to the same site (Moneycontrol's 50 in a row) skips a new TLS handshake.
        try {
            return read(c.getInputStream());
        } catch (Exception e) {
            c.disconnect();
            throw e;
        }
    }

    private static String read(InputStream in) throws Exception {
        try (InputStream i = in) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            for (int n; (n = i.read(buf)) > 0; ) out.write(buf, 0, n);
            return out.toString("UTF-8");
        }
    }

    // ---- Views ----

    // Name and open dot on top; under it the value, small, and the change, big.
    private View card(String name, boolean futures) {
        LinearLayout card = new LinearLayout(ctx);
        card.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(px(20), 0, px(20), 0);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0x14FFFFFF);
        bg.setCornerRadius(px(16));
        if (futures) bg.setStroke(px(2), 0x38FFFFFF, px(8), px(6)); // dashed: futures
        card.setBackground(bg);

        LinearLayout top = new LinearLayout(ctx);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView n = text(px(27), 0xFFFFFFFF, semibold);
        n.setText(name);
        n.setSingleLine(true);
        top.addView(n, new LinearLayout.LayoutParams(0, -2, 1));
        View dot = new View(ctx);
        dot.setTag("dot");
        top.addView(dot, new LinearLayout.LayoutParams(px(12), px(12)));
        card.addView(top);

        LinearLayout bottom = new LinearLayout(ctx);
        bottom.setGravity(Gravity.BOTTOM);
        TickText v = tick(px(21), regular);
        v.setTextColor(STRIP_VALUE);
        v.setPadding(px(6), 0, px(6), 0); // room for the update highlight
        v.setTag("value");
        v.setText("—");
        v.setFontFeatureSettings("tnum");
        bottom.addView(withHot(v, Gravity.START | Gravity.CENTER_VERTICAL), new LinearLayout.LayoutParams(0, -2, 1));
        TickText c = tick(px(29), semibold);
        c.setPadding(px(6), 0, px(6), 0);
        c.setTag("pct");
        c.setFontFeatureSettings("tnum");
        bottom.addView(withHot(c, Gravity.CENTER));
        card.addView(bottom);
        dot(dot, false);
        return card;
    }

    private void showStrip() {
        DecimalFormat two = new DecimalFormat("#,##0.00");
        long now = System.currentTimeMillis();
        for (Map.Entry<String, Quote> e : quotes.entrySet()) {
            Quote q = e.getValue();
            List<View> l = cards.get(e.getKey());
            if (l == null) continue;
            Double was = lastQuote.put(e.getKey(), q.value);
            boolean moved = was != null && was != q.value; // shown in the "Update style", like the grid
            int ink = q.pct >= 0 ? 0xFF3DDC84 : 0xFFFF6B6B;
            for (View card : l) {
                TickText v = card.findViewWithTag("value"), c = card.findViewWithTag("pct");
                String oldV = v.getText().toString(), oldC = c.getText().toString();
                v.setText(two.format(q.value));
                c.setText(String.format(Locale.US, "%s %.2f%%", q.pct >= 0 ? "▲" : "▼", Math.abs(q.pct)));
                c.setTextColor(ink);
                if (moved) {
                    tickle(q.value > was, v, oldV);
                    tickle(q.value > was, c, oldC);
                }
                dot(card.findViewWithTag("dot"), now - q.time < OPEN_AGE);
            }
        }
    }

    private static void dot(View v, boolean open) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(open ? 0xFF3DDC84 : 0x40FFFFFF);
        v.setBackground(d);
    }

    private void showGrid(List<Stock> stocks) {
        grid.removeAllViews();
        cells.clear();
        records.clear();
        badges = new FrameLayout(ctx); // added after the rows, so drawn over them
        int w = grid.getLayoutParams().width, h = grid.getLayoutParams().height, gap = Math.max(1, px(3));
        int rows = (stocks.size() + COLS - 1) / COLS;
        // One size for every name: the widest symbol just fits its box on one line.
        Paint paint = new Paint();
        paint.setTypeface(NAME_FONT);
        paint.setTextSize(px(100));
        float widest = 1;
        for (Stock s : stocks) widest = Math.max(widest, paint.measureText(s.symbol));
        float nameSize = Math.min(px(40), px(100) * (w / COLS - gap - px(16)) / widest);
        FrameLayout row = null;
        for (int i = 0; i < stocks.size(); i++) {
            Stock s = stocks.get(i);
            int c = i % COLS, r = i / COLS;
            int x = c * w / COLS, y = r * h / rows;
            int cw = (c + 1) * w / COLS - x - (c < COLS - 1 ? gap : 0);
            int ch = (r + 1) * h / rows - y - (r < rows - 1 ? gap : 0);
            if (c == 0) {
                row = new FrameLayout(ctx);
                row.setLayerType(View.LAYER_TYPE_HARDWARE, null);
                grid.addView(row, at(0, y, w, ch));
            }
            Cell cell = new Cell();
            cell.row = row;
            cell.x = x; cell.y = 0; cell.w = cw; cell.h = ch; // within its row
            cell.gy = y;
            cell.box = new LinearLayout(ctx);
            cell.box.setOrientation(LinearLayout.VERTICAL);
            cell.box.setGravity(Gravity.CENTER);
            cell.name = text(Math.round(nameSize), 0, NAME_FONT);
            cell.name.setGravity(Gravity.CENTER);
            cell.name.setSingleLine(true);
            cell.name.setText(s.symbol);
            cell.box.addView(cell.name);
            cell.price = tick(px(26), PRICE_FONT);
            cell.price.setFontFeatureSettings("tnum");
            cell.price.setGravity(Gravity.CENTER);
            cell.price.setPadding(px(10), 0, px(10), 0); // room for the change highlight
            cell.box.addView(withHot(cell.price, Gravity.CENTER), spaced());
            cell.pct = tick(px(28), semibold);
            cell.pct.setFontFeatureSettings("tnum");
            cell.pct.setGravity(Gravity.CENTER);
            cell.pct.setPadding(px(10), 0, px(10), 0);
            cell.box.addView(withHot(cell.pct, Gravity.CENTER), spaced());
            row.addView(cell.box, at(x, 0, cw, ch));
            cells.put(s.symbol, cell);
            paint(cell, s);
        }
        grid.addView(badges, new FrameLayout.LayoutParams(-1, -1));
        shown = stocks;
    }

    // One box's colour, numbers and 52-week marker, flashed if its price moved.
    private void paint(Cell c, Stock s) {
        int heat = shade(s.pct, CAPS[setting(2)]), ink = ink(heat); // the box's colour is set in showRecord()
        c.name.setTextColor(ink);
        c.price.setTextColor(ink);
        c.pct.setTextColor(ink);
        c.price.setText(priceText(s.price));
        c.pct.setText(pctText(s.pct));
        // The diamond is added once at the box's left edge and then only moved and recoloured: adding
        // and removing views makes Android lay out the whole screen again.
        if (s.high52 > s.low52 && setting(0) == 0) { // 52-week position: left edge = low, right edge = high
            int d = px(14), inset = px(14);
            double t = (s.price - s.low52) / (s.high52 - s.low52);
            if (c.diamond == null) {
                c.diamond = diamond(0);
                c.row.addView(c.diamond, at(c.x, c.y + c.h - px(22), d, d));
            }
            ((android.graphics.drawable.ShapeDrawable) c.diamond.getBackground()).getPaint().setColor(ink & 0xC8FFFFFF);
            c.diamond.getBackground().invalidateSelf();
            c.diamond.setTranslationX(inset + Math.round(t * (c.w - 2 * inset)) - d / 2);
            c.diamond.setVisibility(View.VISIBLE);
            showRecord(c, heat, record(s));
        } else {
            if (c.diamond != null) c.diamond.setVisibility(View.GONE);
            showRecord(c, heat, 0);
        }
        Double was = lastPrice.put(s.symbol, s.price), wasPct = lastPct.put(s.symbol, s.pct);
        if (was == null || was == s.price) return;
        boolean up = s.price > was;
        // The old text from the old numbers, not from the box: a full redraw makes new boxes.
        tickle(up, c.price, priceText(was));
        tickle(up, c.pct, wasPct == null ? "" : pctText(wasPct));
    }

    // A number that moved, shown in the chosen "Update style": flashed, rolled or marked.
    private void tickle(boolean up, TickText t, String old) {
        if (setting(4) == 3) return; // None
        if (setting(4) == 1) t.roll(old, up);
        else highlight(up, t, old, setting(4) == 0);
        unlayered(t, setting(4) == 1 ? TickText.ROLL_MS : 2500);
    }

    // While a box or strip card animates, the grid (or the card) draws straight to the screen
    // instead of into its GPU layer, and gets the layer back when the last animation ends. A layer
    // changing every frame is redrawn every frame, all of it, and this TV's GPU (a Mali-470) fell
    // behind: the strip stuttered through each update. Drawn straight, nothing is redrawn: the
    // animations only change how see-through the highlight copies are.
    private final Map<View, Integer> animating = new HashMap<>();

    private void unlayered(View t, long ms) {
        View v = t;
        while (v != null && v.getLayerType() != View.LAYER_TYPE_HARDWARE && !animating.containsKey(v))
            v = v.getParent() instanceof View ? (View) v.getParent() : null;
        if (v == null) return;
        final View box = v;
        Integer n = animating.get(box);
        if (n == null) box.setLayerType(View.LAYER_TYPE_NONE, null);
        animating.put(box, n == null ? 1 : n + 1);
        ui.postDelayed(() -> {
            int left = animating.get(box) - 1;
            if (left > 0) { animating.put(box, left); return; }
            animating.remove(box);
            box.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        }, ms + 100);
    }

    private String priceText(double price) {
        return new DecimalFormat(setting(6) == 1 ? "#,##0.00" : "#,##0").format(price);
    }

    private static String pctText(double pct) {
        return String.format(Locale.US, "%s%.2f%%", pct >= 0 ? "+" : "−", Math.abs(pct));
    }

    // A number with its highlight copy on top: the same text in white on green or red, normally
    // hidden. A flash or mark sets the copy up once and then only fades it out, which the GPU does
    // without redrawing anything. (Fading the number's own colours meant redrawing its text every
    // frame, and with a few dozen boxes at once the TV's CPU couldn't keep up: the strip stuttered.)
    private FrameLayout withHot(TickText t, int gravity) {
        FrameLayout w = new FrameLayout(ctx);
        w.addView(t, new FrameLayout.LayoutParams(-2, -2, gravity));
        TextView hot = new TextView(ctx) {
            // Faded as one with its pill, not via an offscreen copy (slow on this GPU).
            @Override public boolean hasOverlappingRendering() { return false; }
        };
        hot.setTextSize(TypedValue.COMPLEX_UNIT_PX, t.getTextSize());
        hot.setTypeface(t.getTypeface());
        hot.setIncludeFontPadding(false);
        hot.setFontFeatureSettings("tnum");
        hot.setPadding(t.getPaddingLeft(), t.getPaddingTop(), t.getPaddingRight(), t.getPaddingBottom());
        hot.setTextColor(0xFFFFFFFF);
        hot.setVisibility(View.INVISIBLE);
        w.addView(hot, new FrameLayout.LayoutParams(-2, -2, gravity));
        t.hot = hot;
        return w;
    }

    // Bloomberg: the whole number on a pill. Trading terminal: from the first character that changed
    // to the end, so a rise from 1,249 to 1,251 marks "51". Held a moment, then faded out.
    private void highlight(boolean up, TickText t, String old, boolean whole) {
        final TextView hot = t.hot;
        String now = t.getText().toString();
        int k = 0;
        if (!whole && old.length() == now.length()) while (k < now.length() && old.charAt(k) == now.charAt(k)) k++;
        if (k >= now.length()) return;
        int colour = up ? 0xFF0A7F40 : 0xFFD12A3B; // white text reads at 4.5:1 or better on both
        if (whole) {
            GradientDrawable pill = new GradientDrawable();
            pill.setCornerRadius(px(8));
            pill.setColor(colour);
            hot.setBackground(pill);
            hot.setText(now);
        } else {
            hot.setBackground(null);
            android.text.SpannableString sp = new android.text.SpannableString(now);
            sp.setSpan(new android.text.style.ForegroundColorSpan(0), 0, k, 0); // the unchanged part shows through
            sp.setSpan(new android.text.style.BackgroundColorSpan(colour), k, now.length(), 0);
            hot.setText(sp);
        }
        hot.setAlpha(1);
        hot.setVisibility(View.VISIBLE);
        final int gen = ++t.hotGen;
        final TickText owner = t;
        tween(2500, f -> {
            if (owner.hotGen != gen) return; // a newer change has taken over
            hot.setAlpha(f < 0.4f ? 1 : 1 - (f - 0.4f) / 0.6f); // hold, then fade
            if (f >= 1) hot.setVisibility(View.INVISIBLE);
        });
    }

    // A single stock's new price, from Moneycontrol: only its box is redrawn.
    private void showStock(Stock fresh) {
        List<Stock> now = shown;
        if (now == null) return;
        for (int i = 0; i < now.size(); i++) {
            if (!now.get(i).symbol.equals(fresh.symbol)) continue;
            Stock s = copy(now.get(i));
            s.price = fresh.price;
            s.pct = fresh.pct;
            s.dayHigh = fresh.dayHigh;
            s.dayLow = fresh.dayLow;
            if (fresh.high52 > fresh.low52) { s.high52 = Math.max(fresh.high52, s.price); s.low52 = Math.min(fresh.low52, s.price); }
            widen(s);
            List<Stock> next = new ArrayList<>(now);
            next.set(i, s);
            Cell c = cells.get(s.symbol);
            if (c == null) { showGrid(next); return; }
            shown = next;
            paint(c, s);
            return;
        }
    }

    // A 52-week high or low needs today's range: a source without it (NSE's list) is taken at its
    // price, so the high and low take in the day's too.
    private static void widen(Stock s) {
        if (s.dayHigh > s.high52 && s.high52 > 0) s.high52 = s.dayHigh;
        if (s.dayLow > 0 && s.dayLow < s.low52) s.low52 = s.dayLow;
    }

    // 1 if the stock touched its 52-week high today, -1 its low, else 0. The high wins if both.
    static int record(Stock s) {
        if (!(s.high52 > s.low52) || s.low52 <= 0) return 0;
        double hi = s.dayHigh > 0 ? Math.max(s.dayHigh, s.price) : s.price;
        double lo = s.dayLow > 0 ? Math.min(s.dayLow, s.price) : s.price;
        if (hi >= s.high52 * (1 - 1e-6)) return 1;
        if (lo <= s.low52 * (1 + 1e-6)) return -1;
        return 0;
    }

    // A box at a 52-week high or low gets a white pill with a thin black edge in its top corner, and
    // "52W HIGH" or "52W LOW" blinking inside it in dark text, so it reads on any box colour. The
    // labels live on the grid's top layer, not in the boxes' rows: the rows are drawn once into GPU
    // layers, and something changing inside one would make the GPU redraw that whole row every frame
    // (what made the strip stutter before). Up here only the text's see-through changes, which the
    // GPU applies without redrawing anything, in the frame the strip draws anyway.
    private void showRecord(Cell c, int heat, int record) {
        c.box.setBackgroundColor(heat);
        if (record == 0) {
            if (c.badge != null) c.badge.setVisibility(View.GONE);
            records.remove(c);
            return;
        }
        if (c.badge == null) { // made once, then only shown or hidden: adding views lays out the screen again
            c.badgeText = new TextView(ctx) {
                // Faded straight, not via an offscreen copy (slow on this GPU).
                @Override public boolean hasOverlappingRendering() { return false; }
            };
            c.badgeText.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(15));
            c.badgeText.setTextColor(0xFF161616); // dark on white: about 18:1
            c.badgeText.setTypeface(semibold);
            c.badgeText.setIncludeFontPadding(false);
            c.badgeText.setLetterSpacing(0.04f);
            c.badge = new FrameLayout(ctx);
            c.badge.setPadding(px(7), px(2), px(7), px(3));
            GradientDrawable pill = new GradientDrawable();
            pill.setCornerRadius(px(4));
            pill.setColor(0xFFFFFFFF);
            pill.setStroke(Math.max(1, px(1)), 0xFF000000);
            c.badge.setBackground(pill);
            c.badge.addView(c.badgeText, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
            FrameLayout corner = new FrameLayout(ctx); // the box's size, so the pill can sit in its corner
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
            lp.setMargins(0, px(7), px(7), 0);
            corner.addView(c.badge, lp);
            badges.addView(corner, at(c.x, c.gy, c.w, c.h));
        }
        c.badgeText.setText(record > 0 ? "52W HIGH" : "52W LOW");
        c.badge.setVisibility(View.VISIBLE);
        if (!records.contains(c)) records.add(c);
    }

    // Every frame while any record is shown: all labels blink together. Shown most of the time, then a
    // quick fade out and back, well under the three flashes a second that can trouble some viewers.
    private void blink(long now) {
        float f = (now % BLINK_NS) / (float) BLINK_NS;
        float a = f < 0.55f ? 1 : (float) (0.5 + 0.5 * Math.cos(2 * Math.PI * (f - 0.55f) / 0.45f));
        for (Cell c : records) c.badgeText.setAlpha(a);
    }

    // A square turned 45 degrees.
    private View diamond(int colour) {
        android.graphics.Path p = new android.graphics.Path();
        p.moveTo(0.5f, 0);
        p.lineTo(1, 0.5f);
        p.lineTo(0.5f, 1);
        p.lineTo(0, 0.5f);
        p.close();
        android.graphics.drawable.ShapeDrawable d =
                new android.graphics.drawable.ShapeDrawable(new android.graphics.drawable.shapes.PathShape(p, 1, 1));
        d.getPaint().setColor(colour);
        View v = new View(ctx);
        v.setBackground(d);
        return v;
    }

    interface Step { void at(float done); }

    // Calls step every frame for ms milliseconds, with how far along it is, 0 to 1 (always ends on 1).
    private static void tween(final long ms, final Step step) {
        final long start = System.nanoTime(); // the same clock as frame times
        Choreographer.getInstance().postFrameCallback(new Choreographer.FrameCallback() {
            @Override public void doFrame(long now) {
                float f = Math.max(0, Math.min(1, (now - start) / 1e6f / ms));
                step.at(f);
                if (f < 1) Choreographer.getInstance().postFrameCallback(this);
            }
        });
    }

    private static Stock copy(Stock o) {
        Stock s = new Stock();
        s.symbol = o.symbol;
        s.weight = o.weight;
        s.price = o.price;
        s.pct = o.pct;
        s.high52 = o.high52;
        s.low52 = o.low52;
        s.dayHigh = o.dayHigh;
        s.dayLow = o.dayLow;
        return s;
    }

    // Demo data: the shown stocks with about a dozen prices nudged up or down by up to 1%.
    private static List<Stock> jiggle(List<Stock> from) {
        java.util.Random r = new java.util.Random();
        List<Stock> out = new ArrayList<>();
        for (Stock o : from) {
            Stock s = copy(o);
            if (r.nextInt(4) == 0) {
                double d = (r.nextDouble() * 2 - 1) / 100;
                s.price = Math.round(o.price * (1 + d) * 20) / 20.0; // NSE ticks are 5 paise
                s.pct = ((1 + o.pct / 100) * s.price / o.price - 1) * 100;
            }
            out.add(s);
        }
        // So the record marks can be seen: the first box at a 52-week high, the last at a low.
        if (out.size() > 1) {
            out.get(0).dayHigh = out.get(0).high52;
            out.get(out.size() - 1).dayLow = out.get(out.size() - 1).low52;
        }
        return out;
    }

    // Light red or green for a small move, deepening to full at ±cap% (3 unless changed in Settings):
    // the darker the box, the bigger the move.
    static int shade(double pct, double cap) {
        int[] from = pct >= 0 ? new int[] {190, 236, 202} : new int[] {255, 196, 200},
              to = pct >= 0 ? new int[] {8, 92, 46} : new int[] {140, 16, 32};
        // Mid shades too light for white text and too dark for black are skipped: one step deeper.
        for (double t = Math.min(Math.abs(pct) / cap, 1); ; t = Math.min(t + 0.01, 1)) {
            int r = (int) Math.round(from[0] + (to[0] - from[0]) * t), g = (int) Math.round(from[1] + (to[1] - from[1]) * t),
                b = (int) Math.round(from[2] + (to[2] - from[2]) * t);
            int c = 0xFF000000 | r << 16 | g << 8 | b;
            if (t >= 1 || contrast(ink(c), c) >= 4.5) return c;
        }
    }

    // Text on a box: white or near-black, whichever reads better (near-black on the light boxes).
    static int ink(int bg) {
        return contrast(0xFFFFFFFF, bg) >= contrast(0xFF181416, bg) ? 0xFFFFFFFF : 0xFF181416;
    }

    static double contrast(int a, int b) {
        double x = luminance(a), y = luminance(b);
        return (Math.max(x, y) + 0.05) / (Math.min(x, y) + 0.05);
    }

    private static double luminance(int c) {
        double l = 0;
        double[] w = {0.2126, 0.7152, 0.0722};
        for (int i = 0; i < 3; i++) {
            double v = (c >> (16 - 8 * i) & 0xFF) / 255.0;
            l += w[i] * (v <= 0.03928 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4));
        }
        return l;
    }

    // Grid text, built into Android: condensed bold names (narrow, so they can be bigger) and medium
    // prices (regular is too thin against the colours from across a room).
    private final Typeface NAME_FONT = Typeface.create("sans-serif-condensed", Typeface.BOLD),
            PRICE_FONT = Typeface.create("sans-serif-medium", Typeface.NORMAL);

    // A small gap above each line under the name, so the three lines read apart.
    private LinearLayout.LayoutParams spaced() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2); // as wide as the text: the box centres it
        lp.topMargin = px(5);
        return lp;
    }

    private TickText tick(int size, Typeface tf) {
        TickText t = new TickText(ctx);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, size);
        t.setIncludeFontPadding(false);
        t.setTypeface(tf);
        return t;
    }

    private TextView text(int size, int color, Typeface tf) {
        TextView t = new TextView(ctx);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, size);
        t.setTextColor(color);
        t.setIncludeFontPadding(false);
        if (tf != null) t.setTypeface(tf);
        return t;
    }

    private int px(int v) { return Math.round(v * scale); }

    private static FrameLayout.LayoutParams at(int x, int y, int w, int h) {
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(w, h);
        lp.leftMargin = x;
        lp.topMargin = y;
        return lp;
    }
}
