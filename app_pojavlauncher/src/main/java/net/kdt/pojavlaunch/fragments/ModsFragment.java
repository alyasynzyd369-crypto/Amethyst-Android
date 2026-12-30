package net.kdt.pojavlaunch.fragments;

import android.content.Context;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import net.kdt.pojavlaunch.PojavApplication;
import net.kdt.pojavlaunch.R;
import net.kdt.pojavlaunch.Tools;

import org.apache.commons.io.IOUtils;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Lists the mods of the selected profile, toggles them and exports them as a ZIP. */
public class ModsFragment extends Fragment {
    public static final String TAG = "ModsFragment";
    public static final String ARG_GAME_DIR = "game_dir";
    private static final String DISABLED = ".disabled";

    private final List<File> mMods = new ArrayList<>();
    private File mModsDir;
    private ListView mList;
    private ArrayAdapter<String> mAdapter;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        Context context = inflater.getContext();
        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundResource(R.color.background_app);

        Button export = new Button(context);
        export.setText(R.string.mods_export);
        export.setOnClickListener(v -> export(v.getContext().getApplicationContext()));
        root.addView(export);

        TextView empty = new TextView(context);
        empty.setText(R.string.mods_empty);
        root.addView(empty);

        mList = new ListView(context);
        mList.setChoiceMode(ListView.CHOICE_MODE_MULTIPLE);
        mList.setEmptyView(empty);
        root.addView(mList, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        return root;
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        mModsDir = new File(requireArguments().getString(ARG_GAME_DIR), "mods");
        mAdapter = new ArrayAdapter<>(view.getContext(), android.R.layout.simple_list_item_multiple_choice);
        mList.setAdapter(mAdapter);
        mList.setOnItemClickListener((parent, item, position, id) -> toggle(position));
        reload();
    }

    private void reload() {
        mMods.clear();
        mAdapter.clear();
        File[] files = mModsDir.listFiles(f -> f.isFile()
                && (f.getName().endsWith(".jar") || f.getName().endsWith(".jar" + DISABLED)));
        if (files == null) return;
        Arrays.sort(files);
        for (File file : files) {
            mMods.add(file);
            mAdapter.add(file.getName().replace(DISABLED, ""));
        }
        for (int i = 0; i < mMods.size(); i++) {
            mList.setItemChecked(i, !mMods.get(i).getName().endsWith(DISABLED));
        }
    }

    private void toggle(int position) {
        File mod = mMods.get(position);
        String name = mod.getName();
        String newName = name.endsWith(DISABLED) ? name.substring(0, name.length() - DISABLED.length()) : name + DISABLED;
        File target = new File(mModsDir, newName);
        if (target.exists() || !mod.renameTo(target)) {
            Toast.makeText(requireContext(), R.string.mods_toggle_failed, Toast.LENGTH_SHORT).show();
        }
        reload();
    }

    private void export(Context context) {
        if (mMods.isEmpty()) return;
        List<File> mods = new ArrayList<>(mMods);
        PojavApplication.sExecutorService.execute(() -> {
            File zip = new File(Tools.DIR_GAME_HOME, "mods-export.zip");
            try (ZipOutputStream out = new ZipOutputStream(new FileOutputStream(zip))) {
                for (File mod : mods) {
                    out.putNextEntry(new ZipEntry(mod.getName()));
                    try (InputStream in = new FileInputStream(mod)) {
                        IOUtils.copy(in, out);
                    }
                    out.closeEntry();
                }
            } catch (IOException e) {
                Tools.showErrorRemote(e);
                return;
            }
            Tools.runOnUiThread(() -> Tools.openPath(context, zip, true));
        });
    }
}
