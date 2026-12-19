package org.molgenis.emx2.web;

import static org.molgenis.emx2.ColumnType.STRING;

import com.google.common.io.ByteStreams;
import io.javalin.http.Context;
import io.javalin.http.HttpStatus;
import java.io.FileInputStream;
import java.io.InputStream;
import java.net.URLConnection;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.eclipse.jetty.http.MimeTypes;
import org.molgenis.emx2.Constants;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.utils.EnvironmentProperty;

public final class ServeStaticFile {

  private record AppsPath(boolean isFile, boolean isUi, String mimeType, String path) {

    public static AppsPath fromContext(Context ctx) {
      // Dissect the path, so we can check for the folder to serve from
      String[] segments = withoutBasePath(ctx.path(), contextPathOf(ctx)).split("/");
      List<String> parts = new ArrayList<>();

      for (String segment : segments) {
        if (!segment.isEmpty()) {
          parts.add(segment);
        }
      }

      boolean isFile = parts.getLast().contains(".");
      boolean isUi = !isFile && parts.size() > 1 && Objects.equals(parts.get(1), "ui");

      // check if the path starts with apps, if not, remove the first bit <schema>
      if (!Objects.equals(parts.getFirst(), "apps")) {
        parts.set(0, "apps");
      }
      String path = String.join("/", parts);
      return new AppsPath(isFile, isUi, mimeTypeOf(path), path);
    }

    private static String withoutBasePath(String requestPath, String basePath) {
      if (!basePath.isEmpty() && requestPath.startsWith(basePath)) {
        return requestPath.substring(basePath.length());
      }
      return requestPath;
    }
  }

  private ServeStaticFile() {
    // hide constructor
  }

  private static final String CUSTOM_APP_FOLDER = "custom-app/";
  private static final String INTERNAL_APP_FOLDER = "/public_html/";
  private static final String NOT_FOUND = "File not found: ";
  private static final String INDEX_HTML = "/index.html";

  public static final String CUSTOM_APP_PATH =
      (String) EnvironmentProperty.getParameter(Constants.CUSTOM_APP_PATH, "", STRING);

  private static String convertWindowsPathToJarPath(String potentialFile) {
    return potentialFile.replace("\\", "/");
  }

  private static Path getJarDirectory() {

    try {
      Path jarPath =
          Paths.get(
              ServeStaticFile.class.getProtectionDomain().getCodeSource().getLocation().toURI());

      /* Check if we are in the main jar and not in web-api like in IDE */
      if (Files.isRegularFile(jarPath) && !jarPath.toString().contains("webapi")) {
        return jarPath.getParent();
      } else {
        // Running from IDE/CLI (classes folder)
        Path emx2Home = jarPath.getParent();

        do {
          emx2Home = emx2Home.getParent();
        } while (!emx2Home.toString().endsWith("backend"));
        // One more above backend is root
        return emx2Home.getParent();
      }
    } catch (Exception e) {
      throw new MolgenisException("Cannot determine JAR location", e);
    }
  }

  private static boolean tryServeJarApp(Context ctx, String potentialFile, String mimeType) {
    String potentialJarFile = convertWindowsPathToJarPath(potentialFile);

    try (InputStream in = ServeStaticFile.class.getResourceAsStream(potentialJarFile)) {
      // App found inside the jar!
      if (in != null) {
        send(ctx, in, mimeType, urlFolderOfIndex(potentialJarFile));
        return true;
      }
    } catch (Exception internalNotFound) {
      // Catch silently
    }
    return false;
  }

  private static boolean tryServeExternalApp(
      Context ctx, Path root, String potentialFile, String mimeType) {

    try (InputStream in = new FileInputStream(potentialFile)) {
      send(ctx, in, mimeType, urlFolderOfExternalIndex(root, potentialFile));
      return true;

    } catch (Exception internalNotFound) {
      // catch silently
    }
    return false;
  }

  // Serve internal file (classpath resource under the internal apps root)
  public static void serve(Context ctx, String path) {
    Path internalRoot = Path.of(INTERNAL_APP_FOLDER).normalize();
    Path resolved = Path.of(path).normalize();
    if (!resolved.startsWith(internalRoot)) {
      ctx.status(HttpStatus.FORBIDDEN).result(HttpStatus.FORBIDDEN.getMessage());
      return;
    }
    String resourcePath = convertWindowsPathToJarPath(resolved.toString());

    try (InputStream in = ServeStaticFile.class.getResourceAsStream(resourcePath)) {
      send(ctx, in, mimeTypeOf(resourcePath), urlFolderOfIndex(resourcePath));
    } catch (Exception e) {
      ctx.status(404).result(NOT_FOUND + ctx.path());
    }
  }

  public static void serve(Context ctx) {
    AppsPath appsPath = AppsPath.fromContext(ctx);

    String path = appsPath.path;
    String fallbackFileBase = path + "/index.html";

    if (appsPath.isUi) {
      fallbackFileBase = "apps/ui/index.html";
    }

    Path internalAppsDirectory = Paths.get(INTERNAL_APP_FOLDER);
    String requestedInternalFilePath = internalAppsDirectory.resolve(path).normalize().toString();
    String internalFallbackFile =
        internalAppsDirectory.resolve(fallbackFileBase).normalize().toString();

    if (!requestedInternalFilePath.startsWith(internalAppsDirectory.toString())) {
      ctx.status(HttpStatus.FORBIDDEN).result(HttpStatus.FORBIDDEN.getMessage());
      return;
    }

    if (appsPath.isFile) {
      boolean internalRequestFound =
          tryServeJarApp(ctx, requestedInternalFilePath, appsPath.mimeType);
      if (internalRequestFound) {
        return;
      }
    }

    boolean internalFallbackFound = tryServeJarApp(ctx, internalFallbackFile, "text/html");
    if (internalFallbackFound) {
      return;
    }

    // External can not use apps
    path = path.replace("apps/", "");

    // Nothing found, so now check external app
    Path externalAppsDirectory =
        Paths.get(
                Objects.requireNonNullElseGet(
                    CUSTOM_APP_PATH, () -> getJarDirectory() + "/" + CUSTOM_APP_FOLDER))
            .toAbsolutePath()
            .normalize();

    Path requestedExternalFilePath =
        externalAppsDirectory.resolve(path).toAbsolutePath().normalize();
    String externalFallbackFile =
        externalAppsDirectory.resolve(path + "/index.html").toAbsolutePath().normalize().toString();

    if (!requestedExternalFilePath.startsWith(externalAppsDirectory)) {
      // Suspected path traversal: reject the request
      ctx.status(HttpStatus.FORBIDDEN).result(HttpStatus.FORBIDDEN.getMessage());
      return;
    }

    if (appsPath.isFile) {
      boolean externalRequestFound =
          tryServeExternalApp(
              ctx, externalAppsDirectory, requestedExternalFilePath.toString(), appsPath.mimeType);
      if (externalRequestFound) {
        return;
      }
    }

    boolean externalFallbackFound =
        tryServeExternalApp(ctx, externalAppsDirectory, externalFallbackFile, "text/html");
    if (externalFallbackFound) {
      return;
    }

    // Tried out best to serve something, sadly nothing was found!
    ctx.status(404).result(NOT_FOUND + ctx.path());
  }

  private static String contextPathOf(Context ctx) {
    return Objects.requireNonNullElse(ctx.contextPath(), "");
  }

  /** URL folder of a served index.html, taken from the normalized file path; null for others. */
  private static String urlFolderOfIndex(String jarFile) {
    String file = convertWindowsPathToJarPath(jarFile);
    if (!file.endsWith(INDEX_HTML) || !file.startsWith(INTERNAL_APP_FOLDER)) {
      return null;
    }
    return file.substring(INTERNAL_APP_FOLDER.length() - 1, file.length() - "index.html".length());
  }

  private static String urlFolderOfExternalIndex(Path root, String file) {
    Path index = Paths.get(file).toAbsolutePath().normalize();
    if (!"index.html".equals(index.getFileName().toString()) || !index.startsWith(root)) {
      return null;
    }
    String relative = convertWindowsPathToJarPath(root.relativize(index.getParent()).toString());
    return "/apps/" + (relative.isEmpty() ? "" : relative + "/");
  }

  private static String mimeTypeOf(String path) {
    String mimeType = URLConnection.guessContentTypeFromName(path);
    if (mimeType == null) {
      mimeType = MimeTypes.getDefaultMimeByExtension(path);
    }
    return mimeType;
  }

  private static void send(Context ctx, InputStream in, String mimeType, String indexFolder) {
    if (in == null) {
      ctx.status(404).result(NOT_FOUND + ctx.path());
      return;
    }

    if (mimeType == null) {
      mimeType = "application/octet-stream";
    }

    try {
      ctx.header("Content-Type", mimeType);
      byte[] content = ByteStreams.toByteArray(in);
      if (indexFolder != null) {
        content =
            IndexHtml.fill(
                    new String(content, StandardCharsets.ISO_8859_1),
                    contextPathOf(ctx),
                    indexFolder)
                .getBytes(StandardCharsets.ISO_8859_1);
      }
      ctx.result(content);
    } catch (Exception e) {
      ctx.status(404).result(NOT_FOUND + ctx.path());
    }
  }
}
