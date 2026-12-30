package net.kdt.pojavlaunch.modloaders.modpacks.api;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import net.kdt.pojavlaunch.utils.DownloadUtils;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

/** Searches single projects (not modpacks) on Modrinth and CurseForge and resolves their files. */
public class ContentStore {
    public static class Project {
        public final String id, title, description, iconUrl;
        public final long downloads;
        Project(String id, String title, String description, String iconUrl, long downloads) {
            this.id = id;
            this.title = title;
            this.description = description;
            this.iconUrl = iconUrl;
            this.downloads = downloads;
        }
    }

    public static class RemoteFile {
        public String name, url, sha1;
        public final List<String> requiredProjects = new ArrayList<>();
    }

    /** Category indexes match the ones of the content screen: mods, resource packs, shaders, worlds */
    private static final String[] MODRINTH_TYPES = {"mod", "resourcepack", "shader", null};
    private static final int[] CURSEFORGE_CLASSES = {6, 12, 6552, 17};

    private final ApiHandler mModrinth = new ApiHandler("https://api.modrinth.com/v2");
    private final ApiHandler mCurseforge;
    private final boolean mUseCurseforge;

    public ContentStore(boolean useCurseforge, String curseforgeKey) {
        mUseCurseforge = useCurseforge;
        mCurseforge = new ApiHandler("https://api.curseforge.com/v1", curseforgeKey);
    }

    public boolean isCurseforge() { return mUseCurseforge; }

    public static boolean isSupported(boolean curseforge, int category) {
        return curseforge || MODRINTH_TYPES[category] != null;
    }

    /** @param loader fabric, forge, quilt or neoforge for mods, null otherwise */
    public List<Project> search(int category, String query, String mcVersion, String loader) throws IOException {
        HashMap<String, Object> params = new HashMap<>();
        List<Project> projects = new ArrayList<>();
        if (mUseCurseforge) {
            params.put("gameId", 432);
            params.put("classId", CURSEFORGE_CLASSES[category]);
            params.put("searchFilter", query);
            params.put("gameVersion", mcVersion);
            if (loader != null) params.put("modLoaderType", curseforgeLoader(loader));
            params.put("sortField", 2); // popularity
            params.put("sortOrder", "desc");
            params.put("pageSize", 30);
            for (JsonElement e : data(mCurseforge.get("mods/search", params, JsonObject.class))) {
                JsonObject mod = e.getAsJsonObject();
                JsonElement logo = mod.get("logo");
                projects.add(new Project(mod.get("id").getAsString(), mod.get("name").getAsString(),
                        mod.get("summary").getAsString(),
                        logo == null || logo.isJsonNull() ? null : logo.getAsJsonObject().get("thumbnailUrl").getAsString(),
                        mod.get("downloadCount").getAsLong()));
            }
        } else {
            String facets = "[[\"project_type:" + MODRINTH_TYPES[category] + "\"],[\"versions:" + mcVersion + "\"]";
            if (loader != null) facets += ",[\"categories:" + loader + "\"]";
            params.put("facets", facets + "]");
            params.put("query", query);
            params.put("index", query.isEmpty() ? "downloads" : "relevance");
            params.put("limit", 30);
            JsonObject response = mModrinth.get("search", params, JsonObject.class);
            if (response == null) throw new IOException("Modrinth is unreachable");
            for (JsonElement e : response.getAsJsonArray("hits")) {
                JsonObject hit = e.getAsJsonObject();
                JsonElement icon = hit.get("icon_url");
                projects.add(new Project(hit.get("project_id").getAsString(), hit.get("title").getAsString(),
                        hit.get("description").getAsString(),
                        icon == null || icon.isJsonNull() || icon.getAsString().isEmpty() ? null : icon.getAsString(),
                        hit.get("downloads").getAsLong()));
            }
        }
        return projects;
    }

    /** @return the newest compatible file, or null if there is none that may be downloaded */
    public RemoteFile latestFile(String projectId, String mcVersion, String loader) throws IOException {
        HashMap<String, Object> params = new HashMap<>();
        RemoteFile result = new RemoteFile();
        if (mUseCurseforge) {
            params.put("gameVersion", mcVersion);
            if (loader != null) params.put("modLoaderType", curseforgeLoader(loader));
            JsonObject newest = null;
            for (JsonElement e : data(mCurseforge.get("mods/" + projectId + "/files", params, JsonObject.class))) {
                JsonObject file = e.getAsJsonObject();
                if (newest == null || file.get("fileDate").getAsString().compareTo(newest.get("fileDate").getAsString()) > 0) {
                    newest = file;
                }
            }
            // A null download URL means the author does not allow third party launchers
            if (newest == null || newest.get("downloadUrl").isJsonNull()) return null;
            result.name = newest.get("fileName").getAsString();
            result.url = newest.get("downloadUrl").getAsString();
            for (JsonElement e : newest.getAsJsonArray("hashes")) {
                JsonObject hash = e.getAsJsonObject();
                if (hash.get("algo").getAsInt() == 1) result.sha1 = hash.get("value").getAsString();
            }
            for (JsonElement e : newest.getAsJsonArray("dependencies")) {
                JsonObject dependency = e.getAsJsonObject();
                if (dependency.get("relationType").getAsInt() == 3) {
                    result.requiredProjects.add(dependency.get("modId").getAsString());
                }
            }
        } else {
            params.put("game_versions", "[\"" + mcVersion + "\"]");
            if (loader != null) params.put("loaders", "[\"" + loader + "\"]");
            JsonArray versions = mModrinth.get("project/" + projectId + "/version", params, JsonArray.class);
            if (versions == null) throw new IOException("Modrinth is unreachable");
            if (versions.size() == 0) return null;
            JsonObject version = versions.get(0).getAsJsonObject(); // newest first
            JsonArray files = version.getAsJsonArray("files");
            JsonObject file = files.get(0).getAsJsonObject();
            for (JsonElement e : files) {
                if (e.getAsJsonObject().get("primary").getAsBoolean()) file = e.getAsJsonObject();
            }
            result.name = file.get("filename").getAsString();
            result.url = file.get("url").getAsString();
            result.sha1 = file.getAsJsonObject("hashes").get("sha1").getAsString();
            for (JsonElement e : version.getAsJsonArray("dependencies")) {
                JsonObject dependency = e.getAsJsonObject();
                if ("required".equals(dependency.get("dependency_type").getAsString())
                        && !dependency.get("project_id").isJsonNull()) {
                    result.requiredProjects.add(dependency.get("project_id").getAsString());
                }
            }
        }
        // Never let a remote file name escape the destination folder
        result.name = new File(result.name).getName();
        return result;
    }

    public static void download(RemoteFile file, File target) throws IOException {
        DownloadUtils.ensureSha1(target, file.sha1, () -> {
            DownloadUtils.downloadFile(file.url, target);
            return null;
        });
    }

    private static JsonArray data(JsonObject response) throws IOException {
        if (response == null) throw new IOException("CurseForge is unreachable or the API key was rejected");
        return response.getAsJsonArray("data");
    }

    private static int curseforgeLoader(String loader) {
        switch (loader) {
            case "forge": return 1;
            case "fabric": return 4;
            case "quilt": return 5;
            case "neoforge": return 6;
            default: throw new IllegalArgumentException(loader);
        }
    }
}
