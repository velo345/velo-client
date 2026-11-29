package net.veloclient.launcher.launch;

import net.veloclient.launcher.LauncherLog;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileSystemException;
import java.nio.file.Path;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/**
 * When the launcher may not write a folder (a mods folder created by an installer running as admin, a file another program
 * holds, an antivirus lock), asking for the permission and trying again instead of failing (2026-11-28: a player couldn't
 * install Simple Voice Chat - the download failed silently).
 *
 * <p>{@link #grant} gives the signed-in user full control of the folder: Windows asks through its normal admin prompt
 * (icacls run elevated), Linux through pkexec (chown back to the user), macOS through its password prompt. Nothing happens
 * without that prompt being accepted.
 */
public final class FolderAccess {

	private static final String OS = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);

	private FolderAccess() {
	}

	/** Whether {@code e} means "not allowed / in use" rather than a network or disk problem. */
	public static boolean isPermissionProblem(Throwable e) {
		for (Throwable t = e; t != null; t = t.getCause()) {
			if (t instanceof AccessDeniedException) {
				return true;
			}
			if (t instanceof FileSystemException fs) {
				String reason = String.valueOf(fs.getReason()).toLowerCase(Locale.ROOT);
				if (reason.contains("denied") || reason.contains("not permitted") || reason.contains("being used by another process")
						|| reason.contains("in use") || reason.contains("read-only")) {
					return true;
				}
			}
			String message = String.valueOf(t.getMessage()).toLowerCase(Locale.ROOT);
			if (message.contains("access is denied") || message.contains("permission denied") || message.contains("operation not permitted")) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Gives this user full control of {@code folder} (and everything in it) after the system's permission prompt. Blocks
	 * until the prompt was answered and the change ran (max 2 minutes). True when it worked.
	 */
	public static boolean grant(Path folder) {
		String dir = folder.toAbsolutePath().toString();
		try {
			Process process;
			if (OS.contains("win")) {
				String user = System.getenv().getOrDefault("USERDOMAIN", "") + "\\" + System.getenv().getOrDefault("USERNAME", "");
				if (user.startsWith("\\")) {
					user = user.substring(1);
				}
				String ps = "try { $p = Start-Process -FilePath 'icacls.exe' -ArgumentList '\"" + dir.replace("'", "''")
						+ "\" /grant \"" + user.replace("'", "''") + ":(OI)(CI)F\" /T /C /Q' -Verb RunAs -WindowStyle Hidden -Wait -PassThru;"
						+ " exit $p.ExitCode } catch { exit 1223 }";
				String encoded = java.util.Base64.getEncoder().encodeToString(ps.getBytes(StandardCharsets.UTF_16LE));
				process = new ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive", "-WindowStyle", "Hidden", "-EncodedCommand", encoded)
						.redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start();
			} else if (OS.contains("mac")) {
				String user = System.getProperty("user.name");
				String script = "do shell script \"chown -R " + user + " '" + dir.replace("'", "'\\\\''") + "' && chmod -R u+rwX '"
						+ dir.replace("'", "'\\\\''") + "'\" with administrator privileges";
				process = new ProcessBuilder("osascript", "-e", script).redirectErrorStream(true).start();
			} else {
				String user = System.getProperty("user.name");
				process = new ProcessBuilder("pkexec", "sh", "-c", "chown -R \"$1\" \"$2\" && chmod -R u+rwX \"$2\"", "sh", user, dir)
						.redirectErrorStream(true).start();
			}
			if (!process.waitFor(2, TimeUnit.MINUTES)) {
				process.destroy();
				return false;
			}
			boolean ok = process.exitValue() == 0;
			LauncherLog.info("Folder access for " + dir + ": " + (ok ? "granted" : "not granted (exit " + process.exitValue() + ")"));
			return ok;
		} catch (IOException e) {
			LauncherLog.info("Folder access for " + dir + " couldn't be asked for: " + e.getMessage());
			return false;
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			return false;
		}
	}
}
