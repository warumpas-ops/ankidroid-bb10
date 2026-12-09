package com.ankibb10;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.AsyncTask;
import android.os.Bundle;
import android.util.Log;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import com.ankibb10.db.AnkiDatabase;
import com.ankibb10.db.ApkgImporter;
import com.ankibb10.model.Deck;
import com.ankibb10.model.DeckNode;
import com.ankibb10.sync.AnkiWebSyncClient;
import com.ankibb10.sync.SyncManager;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class DeckListActivity extends Activity {
    private static final String TAG = "DeckListActivity";
    private static final int REQ_PICK_APKG = 1001;

    private ListView lvDecks;
    private TextView tvEmpty;
    private ImageButton fabAdd;
    private Button btnReviseFab;
    private ImageButton btnSync, btnOverflow;
    private DeckTreeAdapter adapter;

    private List<Deck> rawDecks = new ArrayList<Deck>();
    private List<DeckNode> rootNodes = new ArrayList<DeckNode>();
    private List<DeckNode> visibleNodes = new ArrayList<DeckNode>();
    private Map<String, Boolean> collapseState = new HashMap<String, Boolean>();

    private SyncManager syncManager;
    private AnkiDatabase ankiDb;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        setContentView(R.layout.activity_deck_list);

        syncManager = new SyncManager(this);
        lvDecks     = (ListView) findViewById(R.id.lv_decks);
        tvEmpty     = (TextView) findViewById(R.id.tv_empty);
        fabAdd      = (ImageButton) findViewById(R.id.fab_add);
        btnReviseFab = (Button) findViewById(R.id.btn_revise_fab);
        btnSync     = (ImageButton) findViewById(R.id.btn_action_sync);
        btnOverflow = (ImageButton) findViewById(R.id.btn_action_overflow);

        adapter = new DeckTreeAdapter();
        lvDecks.setAdapter(adapter);

        lvDecks.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            public void onItemClick(AdapterView<?> parent, View view, int pos, long id) {
                if (pos >= 0 && pos < visibleNodes.size()) {
                    DeckNode node = visibleNodes.get(pos);
                    if (node.deck != null) {
                        startStudy(node.deck);
                    }
                }
            }
        });

        lvDecks.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            public boolean onItemLongClick(AdapterView<?> parent, View view, int pos, long id) {
                if (pos >= 0 && pos < visibleNodes.size()) {
                    final DeckNode node = visibleNodes.get(pos);
                    if (node.deck != null) {
                        String[] opts = new String[]{"Study (FSRS)", "Revise Cards (No FSRS)"};
                        new AlertDialog.Builder(DeckListActivity.this)
                                .setTitle(node.deck.name)
                                .setItems(opts, new DialogInterface.OnClickListener() {
                                    public void onClick(DialogInterface dialog, int which) {
                                        if (which == 0) startStudy(node.deck);
                                        else startRevision(node.deck);
                                    }
                                })
                                .show();
                        return true;
                    }
                }
                return false;
            }
        });

        fabAdd.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                showAddActionDialog();
            }
        });

        if (btnReviseFab != null) {
            btnReviseFab.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    showRevisePickerDialog();
                }
            });
        }

        if (btnSync != null) {
            btnSync.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    doSync();
                }
            });
        }

        if (btnOverflow != null) {
            btnOverflow.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    showOverflowMenu();
                }
            });
        }

        applyTheme();
    }

    private void applyTheme() {
        int bg = ThemeManager.getBackgroundColor(this);
        int toolbar = ThemeManager.getToolbarColor(this);
        View root = findViewById(R.id.root_deck_list);
        if (root != null) root.setBackgroundColor(bg);
        View headers = findViewById(R.id.ll_headers);
        if (headers != null) headers.setBackgroundColor(toolbar);
        if (lvDecks != null) {
            lvDecks.setBackgroundColor(bg);
            lvDecks.setDivider(new android.graphics.drawable.ColorDrawable(ThemeManager.getDividerColor(this)));
            lvDecks.setDividerHeight(1);
        }
        if (btnReviseFab != null) {
            float d = getResources().getDisplayMetrics().density;
            android.graphics.drawable.GradientDrawable gd = new android.graphics.drawable.GradientDrawable();
            gd.setCornerRadius(22 * d);
            gd.setColor(ThemeManager.getCardBackgroundColor(this));
            gd.setStroke((int) Math.max(1, d), ThemeManager.getDividerColor(this));
            btnReviseFab.setBackgroundDrawable(gd);
            btnReviseFab.setTextColor(ThemeManager.getPrimaryTextColor(this));
        }
    }

    private void showOverflowMenu() {
        final CharSequence[] items = {"Add Note", "Create Deck", "Import .apkg", "Theme", "AnkiWeb Account", "Force Upload to AnkiWeb", "Force Download from AnkiWeb", "Settings", "Log Out"};
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle("AnkiDroid");
        builder.setItems(items, new DialogInterface.OnClickListener() {
            public void onClick(DialogInterface dialog, int which) {
                if (which == 0) {
                    showAddNoteDialog(null);
                } else if (which == 1) {
                    showCreateDeckDialog();
                } else if (which == 2) {
                    pickApkg();
                } else if (which == 3) {
                    showThemePicker();
                } else if (which == 4) {
                    showAccountDialog();
                } else if (which == 5) {
                    confirmForceUpload();
                } else if (which == 6) {
                    confirmForceDownload();
                } else if (which == 7) {
                    startActivity(new Intent(DeckListActivity.this, SettingsActivity.class));
                } else if (which == 8) {
                    confirmLogout();
                }
            }
        });
        builder.show();
    }

    private void confirmForceUpload() {
        new AlertDialog.Builder(this)
                .setTitle("Force Upload")
                .setMessage("Upload your phone's study progress to AnkiWeb?\n\nThis will send your completed cards directly to AnkiWeb.\n\nAfter uploading, click Sync on your PC and choose 'Download from AnkiWeb' to see 0 on your PC.")
                .setPositiveButton("Upload", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface dialog, int which) {
                        if (ankiDb != null) {
                            try { ankiDb.close(); } catch (Exception ignored) {}
                            ankiDb = null;
                        }
                        final android.app.ProgressDialog pd = new android.app.ProgressDialog(DeckListActivity.this);
                        pd.setMessage("Uploading to AnkiWeb...");
                        pd.setCancelable(false);
                        pd.show();

                        syncManager.forceUpload(new SyncManager.SyncListener() {
                            public void onProgress(final String msg) {
                                runOnUiThread(new Runnable() {
                                    public void run() { if (pd.isShowing()) pd.setMessage(msg); }
                                });
                            }
                            public void onSuccess(final String msg) {
                                runOnUiThread(new Runnable() {
                                    public void run() {
                                        if (pd.isShowing()) {
                                            try { pd.dismiss(); } catch (Exception ignored) {}
                                        }
                                        new AlertDialog.Builder(DeckListActivity.this)
                                                .setTitle("Upload Complete")
                                                .setMessage(msg)
                                                .setPositiveButton("OK", null)
                                                .show();
                                        loadDecks();
                                    }
                                });
                            }
                            public void onError(final String error) {
                                runOnUiThread(new Runnable() {
                                    public void run() {
                                        if (pd.isShowing()) {
                                            try { pd.dismiss(); } catch (Exception ignored) {}
                                        }
                                        new AlertDialog.Builder(DeckListActivity.this)
                                                .setTitle("Upload Failed")
                                                .setMessage(error)
                                                .setPositiveButton("OK", null)
                                                .show();
                                    }
                                });
                            }
                        });
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showThemePicker() {
        final String[] themes = {"Black (OLED / Pitch Black)", "Plain Dark", "Light"};
        final String[] themeKeys = {ThemeManager.THEME_BLACK, ThemeManager.THEME_DARK, ThemeManager.THEME_LIGHT};
        String current = ThemeManager.getTheme(this);
        int selectedIndex = 0;
        for (int i = 0; i < themeKeys.length; i++) {
            if (themeKeys[i].equals(current)) {
                selectedIndex = i;
                break;
            }
        }

        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle("Select Theme");
        builder.setSingleChoiceItems(themes, selectedIndex, new DialogInterface.OnClickListener() {
            public void onClick(DialogInterface dialog, int which) {
                dialog.dismiss();
                ThemeManager.setTheme(DeckListActivity.this, themeKeys[which]);
                Toast.makeText(DeckListActivity.this, "Theme set to " + themes[which], Toast.LENGTH_SHORT).show();
                applyTheme();
                if (adapter != null) adapter.notifyDataSetChanged();
            }
        });
        builder.setNegativeButton("Cancel", null);
        builder.show();
    }

    private void confirmForceDownload() {
        new AlertDialog.Builder(this)
                .setTitle("Force Download")
                .setMessage("Download the latest collection from AnkiWeb?\n\nThis will pull your exact cards, limits, and settings from AnkiWeb / PC and replace your local collection.")
                .setPositiveButton("Download", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface dialog, int which) {
                        if (ankiDb != null) {
                            try { ankiDb.close(); } catch (Exception ignored) {}
                            ankiDb = null;
                        }
                        final android.app.ProgressDialog pd = new android.app.ProgressDialog(DeckListActivity.this);
                        pd.setMessage("Downloading from AnkiWeb...");
                        pd.setCancelable(false);
                        pd.show();

                        syncManager.forceDownload(new SyncManager.SyncListener() {
                            public void onProgress(final String msg) {
                                runOnUiThread(new Runnable() {
                                    public void run() { if (pd.isShowing()) pd.setMessage(msg); }
                                });
                            }
                            public void onSuccess(final String msg) {
                                runOnUiThread(new Runnable() {
                                    public void run() {
                                        if (pd.isShowing()) {
                                            try { pd.dismiss(); } catch (Exception ignored) {}
                                        }
                                        Toast.makeText(DeckListActivity.this, msg, Toast.LENGTH_SHORT).show();
                                        loadDecks();
                                    }
                                });
                            }
                            public void onError(final String error) {
                                runOnUiThread(new Runnable() {
                                    public void run() {
                                        if (pd.isShowing()) {
                                            try { pd.dismiss(); } catch (Exception ignored) {}
                                        }
                                        new AlertDialog.Builder(DeckListActivity.this)
                                                .setTitle("Download Failed")
                                                .setMessage(error)
                                                .setPositiveButton("OK", null)
                                                .show();
                                    }
                                });
                            }
                        });
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showAccountDialog() {
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle("AnkiWeb Account");

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(24, 16, 24, 16);

        final EditText etEmail = new EditText(this);
        etEmail.setHint("AnkiWeb Email");
        etEmail.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        String savedUser = syncManager != null ? syncManager.getUsername() : "";
        if (savedUser != null && !savedUser.isEmpty()) {
            etEmail.setText(savedUser);
        }
        layout.addView(etEmail);

        final EditText etPass = new EditText(this);
        etPass.setHint("AnkiWeb Password");
        etPass.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        layout.addView(etPass);

        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        sv.addView(layout);
        builder.setView(sv);
        builder.setPositiveButton("Connect & Sync", new DialogInterface.OnClickListener() {
            public void onClick(DialogInterface dialog, int which) {
                final String email = etEmail.getText().toString().trim();
                final String pass = etPass.getText().toString();
                if (email.isEmpty() || pass.isEmpty()) {
                    Toast.makeText(DeckListActivity.this, "Email and password are required", Toast.LENGTH_SHORT).show();
                    return;
                }

                final android.app.ProgressDialog pd = new android.app.ProgressDialog(DeckListActivity.this);
                pd.setMessage("Connecting to AnkiWeb...");
                pd.setCancelable(false);
                pd.show();

                new AsyncTask<Void, String, String>() {
                    boolean ok = false;
                    protected String doInBackground(Void... v) {
                        try {
                            SharedPreferences prefs = getSharedPreferences(SyncManager.PREFS, Context.MODE_PRIVATE);
                            String syncUrl = prefs.getString(SyncManager.KEY_SYNCURL, SyncManager.DEFAULT_URL);
                            AnkiWebSyncClient client = new AnkiWebSyncClient(syncUrl);
                            publishProgress("Authenticating with AnkiWeb...");
                            String hkey = client.authenticate(email, pass);
                            prefs.edit()
                                    .putString(SyncManager.KEY_HOSTKEY, hkey)
                                    .putString(SyncManager.KEY_USER, email)
                                    .putString(SyncManager.KEY_PASS, pass)
                                    .putString(SyncManager.KEY_SYNCURL, client.getSyncBase())
                                    .commit();
                            ok = true;
                            return "Connected successfully!";
                        } catch (Exception e) {
                            ok = false;
                            return e.getMessage() != null ? e.getMessage() : e.toString();
                        }
                    }
                    protected void onProgressUpdate(String... msgs) {
                        if (pd.isShowing() && msgs.length > 0) pd.setMessage(msgs[0]);
                    }
                    protected void onPostExecute(String result) {
                        if (pd.isShowing()) {
                            try { pd.dismiss(); } catch (Exception ignored) {}
                        }
                        if (ok) {
                            Toast.makeText(DeckListActivity.this, "Account connected! Starting sync...", Toast.LENGTH_SHORT).show();
                            doSync();
                        } else {
                            new AlertDialog.Builder(DeckListActivity.this)
                                    .setTitle("Login Failed")
                                    .setMessage(result)
                                    .setPositiveButton("OK", null)
                                    .show();
                        }
                    }
                }.execute();
            }
        });
        builder.setNegativeButton("Cancel", null);
        builder.show();
    }

    private void startStudy(Deck deck) {
        Intent i = new Intent(DeckListActivity.this, StudyActivity.class);
        i.putExtra(StudyActivity.EXTRA_DECK_ID, deck.id);
        i.putExtra(StudyActivity.EXTRA_DECK_NAME, deck.name);
        startActivity(i);
    }

    private void startRevision(Deck deck) {
        startRevision(deck, 25);
    }

    private void startRevision(Deck deck, int limit) {
        Intent i = new Intent(DeckListActivity.this, StudyActivity.class);
        i.putExtra(StudyActivity.EXTRA_DECK_ID, deck.id);
        i.putExtra(StudyActivity.EXTRA_DECK_NAME, deck.name);
        i.putExtra(StudyActivity.EXTRA_REVISION, true);
        i.putExtra(StudyActivity.EXTRA_REVISION_LIMIT, limit);
        startActivity(i);
    }

    private void showRevisePickerDialog() {
        if (!syncManager.hasLocalCollection() || rootNodes == null || rootNodes.isEmpty()) {
            Toast.makeText(this, "No decks loaded", Toast.LENGTH_SHORT).show();
            return;
        }

        final List<Deck> parentDecks = new ArrayList<Deck>();
        final List<Integer> studiedCounts = new ArrayList<Integer>();
        AnkiDatabase db = null;
        try {
            db = new AnkiDatabase(syncManager.getDbPath());
            for (DeckNode root : rootNodes) {
                if (root.deck != null) {
                    parentDecks.add(root.deck);
                    studiedCounts.add(db.countStudiedCards(root.deck.id));
                }
            }
        } catch (Exception e) {
            Toast.makeText(this, "Could not open collection: " + e.getMessage(), Toast.LENGTH_SHORT).show();
            return;
        } finally {
            if (db != null) {
                try { db.close(); } catch (Exception ignored) {}
            }
        }
        if (parentDecks.isEmpty()) {
            Toast.makeText(this, "No parent decks found", Toast.LENGTH_SHORT).show();
            return;
        }

        final float d = getResources().getDisplayMetrics().density;
        final int[] selectedIdx = new int[]{0};
        for (int i = 0; i < studiedCounts.size(); i++) {
            if (studiedCounts.get(i) > 0) {
                selectedIdx[0] = i;
                break;
            }
        }

        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle("Revise Studied Cards");

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (14 * d);
        layout.setPadding(pad, (int) (10 * d), pad, (int) (6 * d));

        TextView tvSub = new TextView(this);
        tvSub.setText("Only cards already studied (no new cards, no algorithm changes):");
        tvSub.setTextSize(11f);
        tvSub.setTextColor(ThemeManager.getSecondaryTextColor(this));
        layout.addView(tvSub);

        final List<Button> deckBtns = new ArrayList<Button>();
        for (int i = 0; i < parentDecks.size(); i++) {
            final int idx = i;
            Deck dk = parentDecks.get(i);
            int cnt = studiedCounts.get(i);
            Button b = new Button(this);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.topMargin = (int) (6 * d);
            b.setLayoutParams(lp);
            b.setAllCaps(false);
            b.setGravity(android.view.Gravity.LEFT | android.view.Gravity.CENTER_VERTICAL);
            b.setPadding((int) (12 * d), (int) (8 * d), (int) (12 * d), (int) (8 * d));
            b.setText(dk.name + "  (" + cnt + " studied)");
            b.setTextSize(13f);
            deckBtns.add(b);
            layout.addView(b);
        }

        TextView tvCountLbl = new TextView(this);
        tvCountLbl.setText("How many cards?");
        tvCountLbl.setTextSize(12f);
        tvCountLbl.setTextColor(ThemeManager.getSecondaryTextColor(this));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        clp.topMargin = (int) (12 * d);
        clp.bottomMargin = (int) (6 * d);
        tvCountLbl.setLayoutParams(clp);
        layout.addView(tvCountLbl);

        final EditText etCount = new EditText(this);
        etCount.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        etCount.setText("25");
        etCount.setHint("type number...");
        etCount.setTextSize(14f);
        etCount.setTextColor(ThemeManager.getPrimaryTextColor(this));
        etCount.setHintTextColor(ThemeManager.getSecondaryTextColor(this));
        etCount.setPadding((int) (10 * d), (int) (8 * d), (int) (10 * d), (int) (8 * d));
        android.graphics.drawable.GradientDrawable inBg = new android.graphics.drawable.GradientDrawable();
        inBg.setCornerRadius(6 * d);
        inBg.setColor(ThemeManager.getCardBackgroundColor(this));
        inBg.setStroke((int) Math.max(1, d), ThemeManager.getDividerColor(this));
        etCount.setBackgroundDrawable(inBg);
        LinearLayout.LayoutParams etLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        etLp.bottomMargin = (int) (6 * d);
        etCount.setLayoutParams(etLp);
        etCount.setSelection(etCount.getText().length());
        layout.addView(etCount);

        LinearLayout chipRow = new LinearLayout(this);
        chipRow.setOrientation(LinearLayout.HORIZONTAL);
        final int[] presets = new int[]{10, 25, 50, 100, 0};
        final String[] labels = new String[]{"10", "25", "50", "100", "All"};
        for (int i = 0; i < presets.length; i++) {
            final int pVal = presets[i];
            Button cb = new Button(this);
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            cp.leftMargin = (int) (2 * d);
            cp.rightMargin = (int) (2 * d);
            cb.setLayoutParams(cp);
            cb.setText(labels[i]);
            cb.setAllCaps(false);
            cb.setTextSize(11f);
            cb.setPadding(2, (int) (6 * d), 2, (int) (6 * d));
            android.graphics.drawable.GradientDrawable cbg = new android.graphics.drawable.GradientDrawable();
            cbg.setCornerRadius(4 * d);
            cbg.setColor(ThemeManager.getCardBackgroundColor(this));
            cbg.setStroke((int) Math.max(1, d), ThemeManager.getDividerColor(this));
            cb.setBackgroundDrawable(cbg);
            cb.setTextColor(ThemeManager.getPrimaryTextColor(this));
            cb.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    int maxAvail = studiedCounts.get(selectedIdx[0]);
                    int val = (pVal == 0) ? Math.max(1, maxAvail) : pVal;
                    etCount.setText(String.valueOf(val));
                    etCount.setSelection(etCount.getText().length());
                }
            });
            chipRow.addView(cb);
        }
        layout.addView(chipRow);

        final Runnable refreshDeckHighlight = new Runnable() {
            public void run() {
                for (int i = 0; i < deckBtns.size(); i++) {
                    Button b = deckBtns.get(i);
                    boolean sel = (i == selectedIdx[0]);
                    android.graphics.drawable.GradientDrawable gd = new android.graphics.drawable.GradientDrawable();
                    gd.setCornerRadius(6 * d);
                    gd.setColor(sel ? 0xFF1E293B : ThemeManager.getCardBackgroundColor(DeckListActivity.this));
                    gd.setStroke((int) Math.max(1, d), sel ? 0xFF60A5FA : ThemeManager.getDividerColor(DeckListActivity.this));
                    b.setBackgroundDrawable(gd);
                    b.setTextColor(sel ? 0xFFFFFFFF : ThemeManager.getPrimaryTextColor(DeckListActivity.this));
                }
            }
        };

        for (int i = 0; i < deckBtns.size(); i++) {
            final int idx = i;
            deckBtns.get(i).setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    selectedIdx[0] = idx;
                    refreshDeckHighlight.run();
                }
            });
        }
        refreshDeckHighlight.run();

        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        sv.addView(layout);
        builder.setView(sv);
        builder.setPositiveButton("Go", new DialogInterface.OnClickListener() {
            public void onClick(DialogInterface dialog, int which) {
                int idx = selectedIdx[0];
                if (studiedCounts.get(idx) <= 0) {
                    Toast.makeText(DeckListActivity.this, "No studied cards in " + parentDecks.get(idx).name + " yet", Toast.LENGTH_SHORT).show();
                    return;
                }
                int limit = 25;
                try {
                    limit = Integer.parseInt(etCount.getText().toString().trim());
                } catch (Exception ignored) {}
                if (limit <= 0) limit = studiedCounts.get(idx);
                startRevision(parentDecks.get(idx), limit);
            }
        });
        builder.setNegativeButton("Cancel", null);
        builder.show();
    }

    @Override
    protected void onResume() {
        super.onResume();
        applyTheme();
        loadDecks();

        if (syncManager != null && syncManager.isLoggedIn() && syncManager.isNetworkAvailable()) {
            syncManager.autoSync(new SyncManager.SyncListener() {
                public void onProgress(String message) {}
                public void onSuccess(String message) {
                    runOnUiThread(new Runnable() {
                        public void run() { loadDecks(); }
                    });
                }
                public void onError(String error) {}
            });
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (ankiDb != null) ankiDb.close();
    }

    private void loadDecks() {
        if (!syncManager.hasLocalCollection()) {
            tvEmpty.setVisibility(View.VISIBLE);
            lvDecks.setVisibility(View.GONE);
            return;
        }
        try {
            AnkiDatabase db = new AnkiDatabase(syncManager.getDbPath());
            rawDecks = db.getDecks();
            db.close();
        } catch (Exception e) {
            Log.e(TAG, "Failed to open collection", e);
            Toast.makeText(this, "Could not open collection: " + e.getMessage(), Toast.LENGTH_LONG).show();
            rawDecks = new ArrayList<Deck>();
        }

        buildTree();

        if (visibleNodes.isEmpty()) {
            tvEmpty.setVisibility(View.VISIBLE);
            lvDecks.setVisibility(View.GONE);
        } else {
            tvEmpty.setVisibility(View.GONE);
            lvDecks.setVisibility(View.VISIBLE);
        }
        adapter.notifyDataSetChanged();
    }

    // -----------------------------------------------------------------------
    // Hierarchical Tree Construction & Flattening
    // -----------------------------------------------------------------------
    private void buildTree() {
        Collections.sort(rawDecks, new Comparator<Deck>() {
            public int compare(Deck a, Deck b) {
                return a.name.compareToIgnoreCase(b.name);
            }
        });

        Map<String, DeckNode> nodeMap = new LinkedHashMap<String, DeckNode>();
        rootNodes = new ArrayList<DeckNode>();

        for (Deck d : rawDecks) {
            String fullName = d.name;
            String[] parts = fullName.split("::");
            String leaf = parts[parts.length - 1];
            int lvl = parts.length - 1;

            DeckNode node = new DeckNode(d, fullName, leaf, lvl);
            if (collapseState.containsKey(fullName)) {
                node.isCollapsed = collapseState.get(fullName);
            } else {
                // Default collapsed so sub-decks stay tucked inside parent folders
                node.isCollapsed = true;
            }
            nodeMap.put(fullName, node);
        }

        for (DeckNode node : nodeMap.values()) {
            int idx = node.fullName.lastIndexOf("::");
            if (idx > 0) {
                String parentName = node.fullName.substring(0, idx);
                DeckNode parent = nodeMap.get(parentName);
                if (parent != null) {
                    parent.children.add(node);
                    parent.hasChildren = true;
                } else {
                    rootNodes.add(node);
                }
            } else {
                rootNodes.add(node);
            }
        }

        for (DeckNode root : rootNodes) {
            computeSums(root);
        }

        rebuildVisibleList();
    }

    private void computeSums(DeckNode node) {
        if (node.deck != null) {
            // AnkiDatabase.getDecks() already includes children via getDeckAndChildrenIds()
            node.sumNew = node.deck.newCount;
            node.sumLearn = node.deck.learnCount;
            node.sumReview = node.deck.reviewCount;
            for (DeckNode child : node.children) {
                computeSums(child);
            }
            return;
        }
        node.sumNew = 0;
        node.sumLearn = 0;
        node.sumReview = 0;
        for (DeckNode child : node.children) {
            computeSums(child);
            node.sumNew += child.sumNew;
            node.sumLearn += child.sumLearn;
            node.sumReview += child.sumReview;
        }
    }

    private void rebuildVisibleList() {
        visibleNodes = new ArrayList<DeckNode>();
        flatten(rootNodes, visibleNodes);
        if (adapter != null) {
            adapter.notifyDataSetChanged();
        }
    }

    private void flatten(List<DeckNode> nodes, List<DeckNode> out) {
        for (DeckNode n : nodes) {
            out.add(n);
            if (n.hasChildren && !n.isCollapsed) {
                flatten(n.children, out);
            }
        }
    }

    // -----------------------------------------------------------------------
    // BlackBerry Q5 Hardware Keyboard Shortcuts
    // -----------------------------------------------------------------------
    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            int keyCode = event.getKeyCode();
            char keyChar = (char) event.getUnicodeChar();
            if (keyChar == 's' || keyChar == 'S' || keyCode == KeyEvent.KEYCODE_S) {
                doSync();
                return true;
            } else if (keyChar == 'a' || keyChar == 'A' || keyCode == KeyEvent.KEYCODE_A) {
                showAddNoteDialog(null);
                return true;
            } else if (keyChar == 'd' || keyChar == 'D' || keyCode == KeyEvent.KEYCODE_D) {
                showCreateDeckDialog();
                return true;
            }
        }
        return super.dispatchKeyEvent(event);
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            char keyChar = (char) event.getUnicodeChar();
            if (keyChar == 's' || keyChar == 'S' || keyCode == KeyEvent.KEYCODE_S) {
                doSync();
                return true;
            } else if (keyChar == 'a' || keyChar == 'A' || keyCode == KeyEvent.KEYCODE_A) {
                showAddNoteDialog(null);
                return true;
            } else if (keyChar == 'd' || keyChar == 'D' || keyCode == KeyEvent.KEYCODE_D) {
                showCreateDeckDialog();
                return true;
            }
        }
        return super.onKeyDown(keyCode, event);
    }

    private void showAddActionDialog() {
        final CharSequence[] items = {"Add Note", "Create Deck", "Import .apkg file"};
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle("Add to Anki");
        builder.setItems(items, new DialogInterface.OnClickListener() {
            public void onClick(DialogInterface dialog, int which) {
                if (which == 0) {
                    showAddNoteDialog(null);
                } else if (which == 1) {
                    showCreateDeckDialog();
                } else if (which == 2) {
                    pickApkg();
                }
            }
        });
        builder.show();
    }

    private void showAddNoteDialog(Deck selectedDeck) {
        if (rawDecks.isEmpty()) {
            Toast.makeText(this, "Please create a deck first", Toast.LENGTH_SHORT).show();
            showCreateDeckDialog();
            return;
        }

        final Deck targetDeck = (selectedDeck != null) ? selectedDeck : rawDecks.get(0);

        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle("Add Note to " + targetDeck.name);

        final EditText etFront = new EditText(this);
        etFront.setHint("Front (Question)");
        etFront.setMinLines(2);

        final EditText etBack = new EditText(this);
        etBack.setHint("Back (Answer)");
        etBack.setMinLines(2);

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(24, 16, 24, 16);
        layout.addView(etFront);
        layout.addView(etBack);
        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        sv.addView(layout);
        builder.setView(sv);

        builder.setPositiveButton("Add", new DialogInterface.OnClickListener() {
            public void onClick(DialogInterface dialog, int which) {
                String front = etFront.getText().toString().trim();
                String back = etBack.getText().toString().trim();
                if (!front.isEmpty()) {
                    try {
                        AnkiDatabase db = new AnkiDatabase(syncManager.getDbPath());
                        db.addNote(targetDeck.id, front, back);
                        db.close();
                        Toast.makeText(DeckListActivity.this, "Note added", Toast.LENGTH_SHORT).show();
                        loadDecks();
                        if (syncManager != null && syncManager.isLoggedIn() && syncManager.isNetworkAvailable()) {
                            syncManager.autoSync(null);
                        }
                    } catch (Exception e) {
                        Log.e(TAG, "addNote error", e);
                    }
                }
            }
        });
        builder.setNegativeButton("Cancel", null);
        builder.show();
    }

    private void showCreateDeckDialog() {
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle("Create New Deck");

        final EditText etName = new EditText(this);
        etName.setHint("Deck Name (use Parent::Child for subdecks)");
        etName.setSingleLine(true);

        LinearLayout layout = new LinearLayout(this);
        layout.setPadding(24, 16, 24, 16);
        layout.addView(etName);
        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        sv.addView(layout);
        builder.setView(sv);

        builder.setPositiveButton("Create", new DialogInterface.OnClickListener() {
            public void onClick(DialogInterface dialog, int which) {
                String name = etName.getText().toString().trim();
                if (!name.isEmpty()) {
                    try {
                        AnkiDatabase db = new AnkiDatabase(syncManager.getDbPath());
                        db.createDeck(name);
                        db.close();
                        Toast.makeText(DeckListActivity.this, "Deck created", Toast.LENGTH_SHORT).show();
                        loadDecks();
                        if (syncManager != null && syncManager.isLoggedIn() && syncManager.isNetworkAvailable()) {
                            syncManager.autoSync(null);
                        }
                    } catch (Exception e) {
                        Log.e(TAG, "createDeck error", e);
                    }
                }
            }
        });
        builder.setNegativeButton("Cancel", null);
        builder.show();
    }

    private void doSync() {
        if (!syncManager.isLoggedIn()) {
            Toast.makeText(this, "Not logged in - log in first", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!syncManager.isNetworkAvailable()) {
            Toast.makeText(this, "Offline: changes are saved locally and will auto-sync when connected", Toast.LENGTH_LONG).show();
            return;
        }

        // Close local database handle before network sync so file operations are completely clean
        if (ankiDb != null) {
            ankiDb.close();
            ankiDb = null;
        }

        final android.app.ProgressDialog pd = new android.app.ProgressDialog(this);
        pd.setMessage("Connecting to AnkiWeb...");
        pd.setIndeterminate(true);
        pd.setCancelable(false);
        pd.show();

        new AsyncTask<Void, String, String>() {
            boolean success = false;
            protected String doInBackground(Void... v) {
                final String[] result = {null};
                syncManager.sync(new SyncManager.SyncListener() {
                    public void onProgress(String msg) { publishProgress(msg); }
                    public void onSuccess(String msg)  { result[0] = msg; success = true; }
                    public void onError(String err)    { result[0] = err; success = false; }
                });
                return result[0];
            }
            protected void onProgressUpdate(String... values) {
                if (values.length > 0 && pd.isShowing()) {
                    pd.setMessage(values[0]);
                }
            }
            protected void onPostExecute(String msg) {
                if (pd.isShowing()) {
                    try { pd.dismiss(); } catch (Exception ignored) {}
                }
                if (success) {
                    Toast.makeText(DeckListActivity.this, msg != null ? msg : "Sync complete!", Toast.LENGTH_SHORT).show();
                    loadDecks();
                } else {
                    final String displayErr = (msg != null && !msg.isEmpty()) ? msg : "Sync failed. Check connection or AnkiWeb credentials.";
                    Toast.makeText(DeckListActivity.this, displayErr, Toast.LENGTH_LONG).show();
                    try {
                        AlertDialog.Builder errBuilder = new AlertDialog.Builder(DeckListActivity.this);
                        errBuilder.setTitle("Sync Notice");
                        errBuilder.setMessage(displayErr);
                        if (displayErr.contains("SESSION_EXPIRED") || displayErr.contains("credentials") || displayErr.contains("Not logged in") || displayErr.contains("403")) {
                            errBuilder.setPositiveButton("Reconnect Account", new DialogInterface.OnClickListener() {
                                public void onClick(DialogInterface d, int which) {
                                    showAccountDialog();
                                }
                            });
                            errBuilder.setNegativeButton("Cancel", null);
                        } else {
                            errBuilder.setPositiveButton("OK", null);
                        }
                        errBuilder.show();
                    } catch (Exception ignored) {}
                }
            }
        }.execute();
    }

    private void pickApkg() {
        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
        i.setType("*/*");
        i.addCategory(Intent.CATEGORY_OPENABLE);
        startActivityForResult(Intent.createChooser(i, "Select .apkg file"), REQ_PICK_APKG);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == REQ_PICK_APKG && resultCode == RESULT_OK && data != null) {
            Uri uri = data.getData();
            importApkg(uri);
        }
    }

    private void importApkg(final Uri uri) {
        Toast.makeText(this, R.string.loading, Toast.LENGTH_SHORT).show();
        final String destPath = syncManager.getDbPath();
        new AsyncTask<Void, Void, Exception>() {
            protected Exception doInBackground(Void... v) {
                try {
                    String tmp = getCacheDir() + "/import_tmp.apkg";
                    ApkgImporter.copyStream(
                            getContentResolver().openInputStream(uri), tmp);
                    ApkgImporter.importApkg(tmp, destPath);
                    return null;
                } catch (Exception e) {
                    return e;
                }
            }
            protected void onPostExecute(Exception e) {
                if (e == null) {
                    Toast.makeText(DeckListActivity.this, R.string.import_success, Toast.LENGTH_SHORT).show();
                    loadDecks();
                } else {
                    Toast.makeText(DeckListActivity.this,
                            getString(R.string.import_failed, e.getMessage()), Toast.LENGTH_LONG).show();
                }
            }
        }.execute();
    }

    private void confirmLogout() {
        new AlertDialog.Builder(this)
                .setMessage(R.string.logout)
                .setPositiveButton(R.string.yes, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        syncManager.logout();
                        startActivity(new Intent(DeckListActivity.this, LoginActivity.class));
                        finish();
                    }
                })
                .setNegativeButton(R.string.no, null)
                .show();
    }

    // -----------------------------------------------------------------------
    // Expandable Hierarchical Deck Adapter
    // -----------------------------------------------------------------------
    private class DeckTreeAdapter extends BaseAdapter {
        private final float density = getResources().getDisplayMetrics().density;

        public int     getCount()         { return visibleNodes.size(); }
        public Object  getItem(int pos)   { return visibleNodes.get(pos); }
        public long    getItemId(int pos) {
            Deck d = visibleNodes.get(pos).deck;
            return d != null ? d.id : pos;
        }

        public View getView(int pos, View cv, ViewGroup parent) {
            if (cv == null) {
                cv = getLayoutInflater().inflate(R.layout.item_deck, parent, false);
            }
            final DeckNode node = visibleNodes.get(pos);

            // 1. Indentation
            View vIndent = cv.findViewById(R.id.view_indent);
            int indentPx = (int)(node.level * 16 * density);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(indentPx, 1);
            vIndent.setLayoutParams(lp);

            // 2. Chevron toggle button
            ImageButton btnToggle = (ImageButton) cv.findViewById(R.id.btn_toggle_expand);
            if (node.hasChildren) {
                btnToggle.setVisibility(View.VISIBLE);
                btnToggle.setClickable(true);
                btnToggle.setFocusable(false);
                btnToggle.setImageResource(node.isCollapsed ? R.drawable.ic_chevron_right : R.drawable.ic_chevron_down);
                btnToggle.setOnClickListener(new View.OnClickListener() {
                    public void onClick(View v) {
                        node.isCollapsed = !node.isCollapsed;
                        collapseState.put(node.fullName, node.isCollapsed);
                        rebuildVisibleList();
                    }
                });
            } else {
                btnToggle.setVisibility(View.INVISIBLE);
                btnToggle.setClickable(false);
                btnToggle.setFocusable(false);
                btnToggle.setOnClickListener(null);
            }

            // 3. Name (Shows leaf name, e.g. "Grammar")
            TextView tvName = (TextView) cv.findViewById(R.id.tv_deck_name);
            tvName.setText(node.displayName);
            tvName.setTypeface(null, node.hasChildren ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);

            tvName.setTextColor(ThemeManager.getPrimaryTextColor(DeckListActivity.this));

            android.graphics.drawable.GradientDrawable gd = new android.graphics.drawable.GradientDrawable();
            gd.setCornerRadius(6 * density);
            gd.setColor(ThemeManager.getCardBackgroundColor(DeckListActivity.this));
            gd.setStroke(1, ThemeManager.getDividerColor(DeckListActivity.this));
            cv.setBackgroundDrawable(gd);

            // 4. Badges (Shows sums if collapsed, deck values if expanded)
            TextView tvNew = (TextView) cv.findViewById(R.id.tv_count_new);
            TextView tvLrn = (TextView) cv.findViewById(R.id.tv_count_learn);
            TextView tvRev = (TextView) cv.findViewById(R.id.tv_count_review);

            int n = (node.hasChildren && node.isCollapsed) ? node.sumNew : (node.deck != null ? node.deck.newCount : 0);
            int l = (node.hasChildren && node.isCollapsed) ? node.sumLearn : (node.deck != null ? node.deck.learnCount : 0);
            int r = (node.hasChildren && node.isCollapsed) ? node.sumReview : (node.deck != null ? node.deck.reviewCount : 0);

            tvNew.setText(String.valueOf(n));
            tvLrn.setText(String.valueOf(l));
            tvRev.setText(String.valueOf(r));

            tvNew.setAlpha(n > 0 ? 1.0f : 0.35f);
            tvLrn.setAlpha(l > 0 ? 1.0f : 0.35f);
            tvRev.setAlpha(r > 0 ? 1.0f : 0.35f);

            return cv;
        }
    }
}