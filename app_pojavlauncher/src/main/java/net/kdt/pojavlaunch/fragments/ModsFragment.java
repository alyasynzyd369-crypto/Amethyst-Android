package net.kdt.pojavlaunch.fragments;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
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

    private final List<File> mFiles = new ArrayList<>();
    private File mGameDir;
    private ListView mList;
    private int mCategory = MODS;
    private int mImportCategory = MODS;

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
        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundResource(R.color.background_app);

        LinearLayout bar = new LinearLayout(context);
        Spinner spinner = new Spinner(context);
        spinner.setAdapter(new ArrayAdapter<>(context, android.R.layout.simple_spinner_dropdown_item,
                new String[]{getString(R.string.content_mods), getString(R.string.content_resourcepacks),
                        getString(R.string.content_shaders), getString(R.string.content_worlds)}));
        spinner.setSelection(mCategory);
        spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                mCategory = position;
                reload();
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {}
        });
        bar.addView(spinner, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        Button importButton = new Button(context);
        importButton.setText(R.string.content_import);
        importButton.setOnClickListener(v -> {
            mImportCategory = mCategory;
            mPicker.launch(new String[]{"*/*"});
        });
        bar.addView(importButton);

        Button exportButton = new Button(context);
        exportButton.setText(R.string.content_export);
        exportButton.setOnClickListener(v -> export(v.getContext().getApplicationContext()));
        bar.addView(exportButton);
        root.addView(bar);

        Button storeButton = new Button(context);
        storeButton.setText(R.string.store_download);
        storeButton.setOnClickListener(v -> showSearchDialog());
        root.addView(storeButton);

        TextView empty = new TextView(context);
        empty.setText(R.string.content_empty);
        root.addView(empty);

        mList = new ListView(context);
        mList.setEmptyView(empty);
        mList.setOnItemClickListener((parent, item, position, id) -> {
            if (mCategory == MODS) toggle(position);
        });
        root.addView(mList, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        return root;
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        mGameDir = new File(requireArguments().getString(ARG_GAME_DIR));
        reload();
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt("category", mCategory);
        outState.putInt("import_category", mImportCategory);
    }

    private void reload() {
        if (mGameDir == null || mList == null) return;
        mFiles.clear();
        File[] files = new File(mGameDir, FOLDERS[mCategory]).listFiles();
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
        mList.setAdapter(new ArrayAdapter<>(mList.getContext(), checkable
                ? android.R.layout.simple_list_item_multiple_choice : android.R.layout.simple_list_item_1, names));
        if (checkable) {
            for (int i = 0; i < mFiles.size(); i++) {
                mList.setItemChecked(i, !mFiles.get(i).getName().endsWith(DISABLED));
            }
        }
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

    private void showSearchDialog() {
        Context context = requireContext();
        int category = mCategory;
        String versionId = requireArguments().getString(ARG_VERSION, "");
        String loader = category == MODS ? detectLoader(versionId) : null;
        if (category == MODS && loader == null) {
            Toast.makeText(context, R.string.store_no_loader, Toast.LENGTH_LONG).show();
            return;
        }
        LinearLayout form = new LinearLayout(context);
        form.setOrientation(LinearLayout.VERTICAL);
        Spinner source = new Spinner(context);
        source.setAdapter(new ArrayAdapter<>(context, android.R.layout.simple_spinner_dropdown_item,
                new String[]{"Modrinth", "CurseForge"}));
        form.addView(source);
        EditText query = new EditText(context);
        query.setHint(R.string.store_query);
        query.setSingleLine();
        form.addView(query);
        EditText version = new EditText(context);
        version.setHint(R.string.store_version);
        version.setSingleLine();
        version.setText(detectVersion(versionId));
        form.addView(version);
        new AlertDialog.Builder(context)
                .setTitle(R.string.store_download)
                .setView(form)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.store_search, (d, w) -> {
                    boolean curseforge = source.getSelectedItemPosition() == 1;
                    String key = getString(R.string.curseforge_api_key);
                    String mcVersion = version.getText().toString().trim();
                    if (!mcVersion.matches("[0-9A-Za-z._-]+")) toast(R.string.store_version);
                    else if (!ContentStore.isSupported(curseforge, category)) toast(R.string.store_worlds_curseforge);
                    else if (curseforge && (key.isEmpty() || key.equals("DUMMY"))) toast(R.string.store_no_key);
                    else search(new ContentStore(curseforge, key), category,
                                query.getText().toString().trim(), mcVersion, loader);
                })
                .show();
    }

    private void search(ContentStore store, int category, String query, String mcVersion, String loader) {
        toast(R.string.store_searching);
        PojavApplication.sExecutorService.execute(() -> {
            try {
                List<ContentStore.Project> projects = store.search(category, query, mcVersion, loader);
                Tools.runOnUiThread(() -> {
                    if (!isAdded()) return;
                    if (projects.isEmpty()) {
                        toast(R.string.store_no_results);
                        return;
                    }
                    String[] titles = new String[projects.size()];
                    for (int i = 0; i < titles.length; i++) titles[i] = projects.get(i).title;
                    new AlertDialog.Builder(requireContext())
                            .setTitle(R.string.store_download)
                            .setItems(titles, (d, which) -> downloadProject(store, category,
                                    projects.get(which).id, mcVersion, loader))
                            .show();
                });
            } catch (IOException | RuntimeException e) {
                Tools.showErrorRemote(e);
            }
        });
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
