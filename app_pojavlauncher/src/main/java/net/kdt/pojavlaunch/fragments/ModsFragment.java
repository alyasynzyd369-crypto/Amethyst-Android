package net.kdt.pojavlaunch.fragments;

import android.content.Context;
import net.kdt.pojavlaunch.modloaders.modpacks.imagecache.ModIconCache;
import android.widget.ScrollView;
import android.widget.ImageView;
import android.widget.GridView;
import android.widget.BaseAdapter;
import android.view.inputmethod.EditorInfo;
import android.view.Gravity;
import android.text.TextUtils;
import android.graphics.drawable.GradientDrawable;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import net.kdt.pojavlaunch.PojavApplication;
import net.kdt.pojavlaunch.R;
import net.kdt.pojavlaunch.Tools;
import net.kdt.pojavlaunch.modloaders.modpacks.api.ContentStore;

import com.google.gson.JsonObject;

import org.apache.commons.io.FileUtils;
import org.apache.commons.io.IOUtils;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/** Imports, lists and exports the mods, resource packs, shaders and worlds of the selected profile. */
public class ModsFragment extends Fragment {
    public static final String TAG = "ModsFragment";
    public static final String ARG_GAME_DIR = "game_dir";
    public static final String ARG_VERSION = "version_id";
    private static final String DISABLED = ".disabled";
    private static final String[] FOLDERS = {"mods", "resourcepacks", "shaderpacks", "saves"};
    private static final int MODS = 0;
    private static final int WORLDS = 3;

    private static final int BACKGROUND = 0xFF12141C;
    private static final int PANEL = 0xFF1C1F2B;
    private static final int ACCENT = 0xFFFFB547;
    private static final int TEXT = 0xFFF2F2F5;
    private static final int MUTED = 0xFF9DA1B1;

    private final List<File> mFiles = new ArrayList<>();
    private final List<ContentStore.Project> mProjects = new ArrayList<>();
    private final Button[] mCategoryButtons = new Button[FOLDERS.length];
    private final ModIconCache mIcons = new ModIconCache();
    private ListView mList;
    private GridView mGrid;
    private LinearLayout mSearchRow;
    private LinearLayout mFileRow;
    private TextView mStatus;
    private EditText mQuery;
    private EditText mVersion;
    private Button mSourceButton;
    private Button mBrowseTab;
    private Button mInstalledTab;
    private int mCategory = MODS;
    private int mImportCategory = MODS;
    private boolean mBrowsing = true;
    private boolean mCurseforge;
    private int mSearchId;
    /** What the shown results were searched with */
    private ContentStore mStore;
    private String mStoreVersion;
    private String mStoreLoader;

    private final ActivityResultLauncher<String[]> mPicker =
            registerForActivityResult(new ActivityResultContracts.OpenDocument(), this::importUri);

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        Context context = inflater.getContext();
        if (savedInstanceState != null) {
            mCategory = savedInstanceState.getInt("category");
            mImportCategory = savedInstanceState.getInt("import_category");
        }
        String versionId = requireArguments().getString(ARG_VERSION, "");

        LinearLayout root = new LinearLayout(context);
        root.setBackgroundColor(BACKGROUND);

        // Side bar with the categories
        LinearLayout side = column(context);
        side.setBackgroundColor(PANEL);
        side.setPadding(dp(8), dp(8), dp(8), dp(8));
        TextView brand = text(context, getString(R.string.store_brand), 18, ACCENT);
        brand.setPadding(dp(8), dp(4), dp(8), dp(8));
        side.addView(brand);
        int[] names = {R.string.content_mods, R.string.content_resourcepacks, R.string.content_shaders, R.string.content_worlds};
        for (int i = 0; i < names.length; i++) {
            int category = i;
            mCategoryButtons[i] = button(context, getString(names[i]), v -> {
                mCategory = category;
                refresh();
            });
            side.addView(mCategoryButtons[i], spaced(-1, -2));
        }
        side.addView(button(context, getString(R.string.store_modpacks), v -> Tools.swapFragment(requireActivity(),
                ModpackCreateFragment.class, ModpackCreateFragment.TAG, null)), spaced(-1, -2));
        ScrollView sideScroll = new ScrollView(context);
        sideScroll.setBackgroundColor(PANEL);
        sideScroll.addView(side);
        root.addView(sideScroll, new LinearLayout.LayoutParams(dp(150), -1));

        LinearLayout content = column(context);
        content.setPadding(dp(8), dp(6), dp(8), dp(6));
        root.addView(content, new LinearLayout.LayoutParams(0, -1, 1));

        LinearLayout tabs = new LinearLayout(context);
        mBrowseTab = button(context, getString(R.string.store_browse), v -> {
            mBrowsing = true;
            refresh();
        });
        mInstalledTab = button(context, getString(R.string.store_installed), v -> {
            mBrowsing = false;
            refresh();
        });
        tabs.addView(mBrowseTab, spaced(0, -2, 1));
        tabs.addView(mInstalledTab, spaced(0, -2, 1));
        content.addView(tabs);

        mSearchRow = new LinearLayout(context);
        mQuery = field(context, R.string.store_query);
        mQuery.setImeOptions(EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        mQuery.setOnEditorActionListener((v, action, event) -> {
            search();
            return true;
        });
        mSearchRow.addView(mQuery, spaced(0, -2, 2));
        mVersion = field(context, R.string.store_version);
        mVersion.setText(detectVersion(versionId));
        mSearchRow.addView(mVersion, spaced(0, -2, 1));
        mSourceButton = button(context, "", v -> {
            mCurseforge = !mCurseforge;
            refresh();
        });
        mSearchRow.addView(mSourceButton, spaced(-2, -2));
        mSearchRow.addView(button(context, getString(R.string.store_search), v -> search()), spaced(-2, -2));
        content.addView(mSearchRow);

        mFileRow = new LinearLayout(context);
        mFileRow.addView(button(context, getString(R.string.content_import), v -> {
            mImportCategory = mCategory;
            mPicker.launch(new String[]{"*/*"});
        }), spaced(0, -2, 1));
        mFileRow.addView(button(context, getString(R.string.content_export),
                v -> export(v.getContext().getApplicationContext())), spaced(0, -2, 1));
        content.addView(mFileRow);

        mStatus = text(context, "", 14, MUTED);
        mStatus.setPadding(dp(4), dp(4), dp(4), dp(4));
        content.addView(mStatus);

        mList = new ListView(context);
        mList.setOnItemClickListener((parent, item, position, id) -> {
            if (mCategory == MODS) toggle(position);
        });
        content.addView(mList, new LinearLayout.LayoutParams(-1, 0, 1));

        mGrid = new GridView(context);
        mGrid.setNumColumns(2);
        mGrid.setHorizontalSpacing(dp(8));
        mGrid.setVerticalSpacing(dp(8));
        mGrid.setAdapter(mCards);
        content.addView(mGrid, new LinearLayout.LayoutParams(-1, 0, 1));
        return root;
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        refresh();
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt("category", mCategory);
        outState.putInt("import_category", mImportCategory);
    }

    /** Applies the selected category, tab and source to the whole screen */
    private void refresh() {
        for (int i = 0; i < mCategoryButtons.length; i++) select(mCategoryButtons[i], i == mCategory);
        select(mBrowseTab, mBrowsing);
        select(mInstalledTab, !mBrowsing);
        mSourceButton.setText(mCurseforge ? "CurseForge" : "Modrinth");
        mSearchRow.setVisibility(mBrowsing ? View.VISIBLE : View.GONE);
        mGrid.setVisibility(mBrowsing ? View.VISIBLE : View.GONE);
        mFileRow.setVisibility(mBrowsing ? View.GONE : View.VISIBLE);
        mList.setVisibility(mBrowsing ? View.GONE : View.VISIBLE);
        if (mBrowsing) search();
        else reload();
    }

    private void reload() {
        if (mList == null) return;
        mFiles.clear();
        File[] files = new File(requireArguments().getString(ARG_GAME_DIR), FOLDERS[mCategory]).listFiles();
        List<String> names = new ArrayList<>();
        if (files != null) {
            Arrays.sort(files);
            for (File file : files) {
                String name = file.getName();
                boolean visible;
                if (mCategory == MODS) visible = file.isFile() && (name.endsWith(".jar") || name.endsWith(".jar" + DISABLED));
                else if (mCategory == WORLDS) visible = file.isDirectory();
                else visible = file.isDirectory() || name.toLowerCase(Locale.ROOT).endsWith(".zip");
                if (!visible) continue;
                mFiles.add(file);
                names.add(name.replace(DISABLED, ""));
            }
        }
        boolean checkable = mCategory == MODS;
        mList.setChoiceMode(checkable ? ListView.CHOICE_MODE_MULTIPLE : ListView.CHOICE_MODE_NONE);
        mList.setAdapter(new ArrayAdapter<String>(mList.getContext(), checkable
                ? android.R.layout.simple_list_item_multiple_choice : android.R.layout.simple_list_item_1, names) {
            @NonNull
            @Override
            public View getView(int position, @Nullable View convertView, @NonNull ViewGroup parent) {
                TextView row = (TextView) super.getView(position, convertView, parent);
                row.setTextColor(TEXT);
                return row;
            }
        });
        if (checkable) {
            for (int i = 0; i < mFiles.size(); i++) {
                mList.setItemChecked(i, !mFiles.get(i).getName().endsWith(DISABLED));
            }
        }
        if (!mBrowsing) {
            mStatus.setText(mFiles.isEmpty() ? R.string.content_empty : R.string.store_installed);
        }
    }

    private void search() {
        int searchId = ++mSearchId;
        mProjects.clear();
        mCards.notifyDataSetChanged();
        int category = mCategory;
        boolean curseforge = mCurseforge;
        String key = getString(R.string.curseforge_api_key);
        String mcVersion = mVersion.getText().toString().trim();
        String loader = category == MODS ? detectLoader(requireArguments().getString(ARG_VERSION, "")) : null;
        String query = mQuery.getText().toString().trim();
        if (category == MODS && loader == null) mStatus.setText(R.string.store_no_loader);
        else if (!mcVersion.matches("[0-9A-Za-z._-]+")) mStatus.setText(R.string.store_version);
        else if (!ContentStore.isSupported(curseforge, category)) mStatus.setText(R.string.store_worlds_curseforge);
        else if (curseforge && (key.isEmpty() || key.equals("DUMMY"))) mStatus.setText(R.string.store_no_key);
        else {
            mStatus.setText(R.string.store_searching);
            ContentStore store = new ContentStore(curseforge, key);
            PojavApplication.sExecutorService.execute(() -> {
                try {
                    List<ContentStore.Project> projects = store.search(category, query, mcVersion, loader);
                    Tools.runOnUiThread(() -> {
                        // A newer search replaced this one
                        if (searchId != mSearchId || !isAdded()) return;
                        mStore = store;
                        mStoreVersion = mcVersion;
                        mStoreLoader = loader;
                        mProjects.addAll(projects);
                        mCards.notifyDataSetChanged();
                        mStatus.setText(projects.isEmpty() ? getString(R.string.store_no_results)
                                : mcVersion + (loader == null ? "" : " · " + loader));
                    });
                } catch (IOException | RuntimeException e) {
                    Tools.runOnUiThread(() -> {
                        if (searchId == mSearchId && isAdded()) mStatus.setText(e.getMessage());
                    });
                }
            });
        }
    }

    private final BaseAdapter mCards = new BaseAdapter() {
        @Override
        public int getCount() { return mProjects.size(); }

        @Override
        public Object getItem(int position) { return mProjects.get(position); }

        @Override
        public long getItemId(int position) { return position; }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            Context context = parent.getContext();
            ContentStore.Project project = mProjects.get(position);
            LinearLayout card = new LinearLayout(context);
            card.setGravity(Gravity.CENTER_VERTICAL);
            card.setPadding(dp(8), dp(8), dp(8), dp(8));
            card.setBackground(rounded(PANEL));

            ImageView icon = new ImageView(context);
            icon.setImageResource(R.drawable.ic_folder);
            card.addView(icon, new LinearLayout.LayoutParams(dp(44), dp(44)));
            if (project.iconUrl != null) {
                // Each card gets a new view, so a late image cannot land on the wrong project
                mIcons.getImage(icon::setImageBitmap,
                        (mStore.isCurseforge() ? "store_cf_" : "store_mr_") + project.id, project.iconUrl);
            }

            LinearLayout info = column(context);
            info.setPadding(dp(8), 0, dp(8), 0);
            info.addView(line(context, project.title, 15, TEXT));
            info.addView(line(context, project.description, 12, MUTED));
            info.addView(line(context, "↓ " + shortCount(project.downloads), 11, MUTED));
            card.addView(info, new LinearLayout.LayoutParams(0, -2, 1));

            Button download = button(context, "⬇", v -> downloadProject(mStore, mCategory, project.id,
                    mStoreVersion, mStoreLoader));
            download.setTextColor(BACKGROUND);
            download.setBackground(rounded(ACCENT));
            card.addView(download, new LinearLayout.LayoutParams(dp(44), dp(44)));
            return card;
        }
    };

    private static String shortCount(long count) {
        if (count >= 1_000_000) return String.format(Locale.US, "%.1fM", count / 1_000_000d);
        if (count >= 1_000) return String.format(Locale.US, "%.1fK", count / 1_000d);
        return String.valueOf(count);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private GradientDrawable rounded(int color) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(10));
        return drawable;
    }

    private static LinearLayout column(Context context) {
        LinearLayout column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        return column;
    }

    private static TextView text(Context context, CharSequence value, int size, int color) {
        TextView view = new TextView(context);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        return view;
    }

    private static TextView line(Context context, CharSequence value, int size, int color) {
        TextView view = text(context, value, size, color);
        view.setSingleLine();
        view.setEllipsize(TextUtils.TruncateAt.END);
        return view;
    }

    private Button button(Context context, CharSequence value, View.OnClickListener listener) {
        Button button = new Button(context);
        button.setText(value);
        button.setAllCaps(false);
        button.setTextColor(TEXT);
        button.setBackground(rounded(PANEL));
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setPadding(dp(10), 0, dp(10), 0);
        button.setOnClickListener(listener);
        return button;
    }

    private void select(Button button, boolean selected) {
        button.setTextColor(selected ? BACKGROUND : TEXT);
        button.setBackground(rounded(selected ? ACCENT : 0xFF262A39));
    }

    private EditText field(Context context, int hint) {
        EditText field = new EditText(context);
        field.setHint(hint);
        field.setSingleLine();
        field.setTextSize(14);
        field.setTextColor(TEXT);
        field.setHintTextColor(MUTED);
        field.setImeOptions(EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        return field;
    }

    private LinearLayout.LayoutParams spaced(int width, int height) {
        return spaced(width, height, 0);
    }

    private LinearLayout.LayoutParams spaced(int width, int height, float weight) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(width, height, weight);
        params.setMargins(dp(3), dp(3), dp(3), dp(3));
        return params;
    }

    private void toggle(int position) {
        File mod = mFiles.get(position);
        String name = mod.getName();
        String newName = name.endsWith(DISABLED) ? name.substring(0, name.length() - DISABLED.length()) : name + DISABLED;
        File target = new File(mod.getParentFile(), newName);
        if (target.exists() || !mod.renameTo(target)) {
            Toast.makeText(requireContext(), R.string.content_toggle_failed, Toast.LENGTH_SHORT).show();
        }
        reload();
    }

    private void importUri(@Nullable Uri uri) {
        if (uri == null) return;
        Context context = requireContext().getApplicationContext();
        File gameDir = new File(requireArguments().getString(ARG_GAME_DIR));
        int category = mImportCategory;
        Toast.makeText(context, R.string.content_importing, Toast.LENGTH_SHORT).show();
        PojavApplication.sExecutorService.execute(() -> {
            int message;
            File temp = null;
            try {
                String name = displayName(context, uri);
                temp = File.createTempFile("import", null, context.getCacheDir());
                try (InputStream in = context.getContentResolver().openInputStream(uri);
                     OutputStream out = new FileOutputStream(temp)) {
                    if (in == null) throw new IOException("Cannot open " + name);
                    IOUtils.copy(in, out);
                }
                message = install(temp, name, new File(gameDir, FOLDERS[category]), category)
                        ? R.string.content_import_done : R.string.content_import_unsupported;
            } catch (IOException e) {
                Tools.showErrorRemote(e);
                return;
            } finally {
                if (temp != null) temp.delete();
            }
            Tools.runOnUiThread(() -> {
                Toast.makeText(context, message, Toast.LENGTH_LONG).show();
                if (isAdded()) reload();
            });
        });
    }

    private static String displayName(Context context, Uri uri) throws IOException {
        try (Cursor cursor = context.getContentResolver().query(uri,
                new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                // Strip any path component supplied by the source app
                return new File(cursor.getString(0)).getName();
            }
        }
        throw new IOException("Cannot read the file name");
    }

    /** @return false if the file is not suitable for this category or would overwrite something */
    private static boolean install(File source, String name, File folder, int category) throws IOException {
        String lower = name.toLowerCase(Locale.ROOT);
        FileUtils.forceMkdir(folder);
        if (category == WORLDS) return lower.endsWith(".zip") && extractWorld(source, name, folder);
        if (category == MODS && lower.endsWith(".zip")) return extractJars(source, folder);
        if (!lower.endsWith(category == MODS ? ".jar" : ".zip")) return false;
        File target = new File(folder, name);
        if (target.exists()) return false;
        FileUtils.copyFile(source, target);
        return true;
    }

    private static boolean extractJars(File source, File folder) throws IOException {
        boolean found = false;
        try (ZipFile zip = new ZipFile(source)) {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                if (entry.isDirectory() || !entry.getName().toLowerCase(Locale.ROOT).endsWith(".jar")) continue;
                File target = new File(folder, new File(entry.getName()).getName());
                if (target.exists()) continue;
                write(zip, entry, target);
                found = true;
            }
        }
        return found;
    }

    private static boolean extractWorld(File source, String zipName, File saves) throws IOException {
        try (ZipFile zip = new ZipFile(source)) {
            // The world root is wherever the shallowest level.dat is
            String root = null;
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                String entry = entries.nextElement().getName();
                if (!entry.equals("level.dat") && !entry.endsWith("/level.dat")) continue;
                String parent = entry.substring(0, entry.length() - "level.dat".length());
                if (root == null || parent.length() < root.length()) root = parent;
            }
            if (root == null) return false;
            String worldName = root.isEmpty() ? zipName.substring(0, zipName.length() - 4) : new File(root).getName();
            if (worldName.isEmpty() || worldName.startsWith(".")) return false;
            File world = new File(saves, worldName);
            if (world.exists()) return false;
            String safePrefix = world.getCanonicalPath() + File.separator;
            boolean complete = false;
            try {
                entries = zip.entries();
                while (entries.hasMoreElements()) {
                    ZipEntry entry = entries.nextElement();
                    if (entry.isDirectory() || !entry.getName().startsWith(root)) continue;
                    File target = new File(world, entry.getName().substring(root.length()));
                    if (!target.getCanonicalPath().startsWith(safePrefix)) throw new IOException("Unsafe path in ZIP");
                    FileUtils.forceMkdir(target.getParentFile());
                    write(zip, entry, target);
                }
                complete = true;
            } finally {
                if (!complete) FileUtils.deleteQuietly(world);
            }
            return true;
        }
    }

    private static void write(ZipFile zip, ZipEntry entry, File target) throws IOException {
        try (InputStream in = zip.getInputStream(entry); OutputStream out = new FileOutputStream(target)) {
            IOUtils.copy(in, out);
        }
    }

    /** Downloads a project along with everything it requires */
    private void downloadProject(ContentStore store, int category, String projectId, String mcVersion, String loader) {
        Context context = requireContext().getApplicationContext();
        File folder = new File(requireArguments().getString(ARG_GAME_DIR), FOLDERS[category]);
        toast(R.string.content_importing);
        PojavApplication.sExecutorService.execute(() -> {
            try {
                FileUtils.forceMkdir(folder);
                ArrayDeque<String> pending = new ArrayDeque<>();
                Set<String> seen = new HashSet<>();
                pending.add(projectId);
                boolean complete = true;
                while (!pending.isEmpty()) {
                    String id = pending.remove();
                    if (!seen.add(id)) continue;
                    ContentStore.RemoteFile file = store.latestFile(id, mcVersion, loader);
                    if (file == null) {
                        complete = false;
                        continue;
                    }
                    // Required projects of packs and worlds may be of another category, only follow mods
                    if (category == MODS) pending.addAll(file.requiredProjects);
                    if (category == WORLDS) {
                        File temp = File.createTempFile("world", null, context.getCacheDir());
                        try {
                            ContentStore.download(file, temp);
                            complete &= extractWorld(temp, file.name, folder);
                        } finally {
                            temp.delete();
                        }
                    } else {
                        File target = new File(folder, file.name);
                        if (!target.exists() && !new File(folder, file.name + DISABLED).exists()) {
                            File part = new File(folder, file.name + ".part");
                            try {
                                ContentStore.download(file, part);
                                if (!part.renameTo(target)) throw new IOException("Cannot save " + file.name);
                            } finally {
                                part.delete();
                            }
                        }
                    }
                }
                int message = complete ? R.string.content_import_done : R.string.store_incomplete;
                Tools.runOnUiThread(() -> {
                    Toast.makeText(context, message, Toast.LENGTH_LONG).show();
                    if (isAdded()) reload();
                });
            } catch (IOException | RuntimeException e) {
                Tools.showErrorRemote(e);
            }
        });
    }

    private void toast(int message) {
        Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show();
    }

    private static String detectLoader(String versionId) {
        String id = versionId.toLowerCase(Locale.ROOT);
        for (String loader : new String[]{"neoforge", "forge", "fabric", "quilt"}) {
            if (id.contains(loader)) return loader;
        }
        return null;
    }

    /** Modded versions name their game version in inheritsFrom */
    private static String detectVersion(String versionId) {
        File json = new File(Tools.DIR_HOME_VERSION + "/" + versionId + "/" + versionId + ".json");
        try {
            JsonObject version = Tools.GLOBAL_GSON.fromJson(Tools.read(json.getAbsolutePath()), JsonObject.class);
            if (version != null && version.has("inheritsFrom")) return version.get("inheritsFrom").getAsString();
        } catch (IOException | RuntimeException ignored) {
            // Not installed yet, the user can type the version
        }
        return versionId.matches("\\d+\\.\\d+(\\.\\d+)?") ? versionId : "";
    }

    private void export(Context context) {
        if (mFiles.isEmpty()) return;
        List<File> files = new ArrayList<>(mFiles);
        String zipName = FOLDERS[mCategory] + "-export.zip";
        PojavApplication.sExecutorService.execute(() -> {
            File zip = new File(Tools.DIR_GAME_HOME, zipName);
            try (ZipOutputStream out = new ZipOutputStream(new FileOutputStream(zip))) {
                for (File file : files) add(out, file, file.getName());
            } catch (IOException e) {
                Tools.showErrorRemote(e);
                return;
            }
            Tools.runOnUiThread(() -> Tools.openPath(context, zip, true));
        });
    }

    private static void add(ZipOutputStream out, File file, String path) throws IOException {
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children == null) throw new IOException("Cannot read " + file);
            for (File child : children) add(out, child, path + "/" + child.getName());
            return;
        }
        out.putNextEntry(new ZipEntry(path));
        try (InputStream in = new FileInputStream(file)) {
            IOUtils.copy(in, out);
        }
        out.closeEntry();
    }
}
