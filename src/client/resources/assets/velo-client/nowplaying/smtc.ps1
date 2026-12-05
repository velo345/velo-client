# Velo Client - Now Playing helper for Windows.
# Reads the system media session (the one Windows shows in its own media flyout) through
# GlobalSystemMediaTransportControls and prints it as one JSON line every 400 ms. Reads commands
# from stdin: toggle | next | prev | seek <ms> | vol <0..1>. Exits when stdin closes (the game quit).
# App volume goes through Core Audio (per-app session volume, the same slider as the Volume Mixer).
$ErrorActionPreference = 'Stop'
# UTF-8 without a byte order mark (a BOM would end up in front of the first line).
$utf8 = New-Object System.Text.UTF8Encoding $false
# Started from javaw there is no console: setting the console encoding then throws "The handle is invalid" and, with
# ErrorActionPreference Stop, ended the helper before its first line - "media controls do nothing" on Windows. Our own
# StreamWriter below sets the encoding anyway, so this is only a nicety.
try { [Console]::OutputEncoding = $utf8 } catch { }
$stdout = New-Object System.IO.StreamWriter ([Console]::OpenStandardOutput()), $utf8
$stdout.AutoFlush = $true

Add-Type -AssemblyName System.Runtime.WindowsRuntime
# Per-app volume needs a little C# (Add-Type runs csc.exe). Antivirus/AppLocker sometimes blocks that - then everything
# else still works and only the volume slider is missing.
$script:hasAppVolume = $true
try {
Add-Type -Language CSharp -TypeDefinition @'
using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Runtime.InteropServices;
namespace VeloMedia {
	[ComImport, Guid("BCDE0395-E52F-467C-8E3D-C4579291692E")] class MMDeviceEnumeratorCom {}
	[ComImport, Guid("A95664D2-9614-4F35-A746-DE8DB63617E6"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
	interface IMMDeviceEnumerator {
		void EnumAudioEndpoints(int dataFlow, int stateMask, out IntPtr devices);
		void GetDefaultAudioEndpoint(int dataFlow, int role, out IMMDevice device);
	}
	[ComImport, Guid("D666063F-1587-4E43-81F1-B948E807363F"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
	interface IMMDevice {
		void Activate(ref Guid iid, int clsCtx, IntPtr activationParams, [MarshalAs(UnmanagedType.IUnknown)] out object iface);
	}
	[ComImport, Guid("77AA99A0-1BD6-484F-8BC7-2C654C9A9B6F"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
	interface IAudioSessionManager2 {
		void GetAudioSessionControl(IntPtr group, int flags, out IntPtr control);
		void GetSimpleAudioVolume(IntPtr group, int flags, out IntPtr volume);
		void GetSessionEnumerator(out IAudioSessionEnumerator sessions);
	}
	[ComImport, Guid("E2F5BB11-0570-40CA-ACDD-3AA01277DEE8"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
	interface IAudioSessionEnumerator {
		void GetCount(out int count);
		void GetSession(int index, out IAudioSessionControl2 session);
	}
	[ComImport, Guid("bfb7ff88-7239-4fc9-8fa2-07c950be9c6d"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
	interface IAudioSessionControl2 {
		void GetState(out int state);
		void GetDisplayName(out IntPtr name);
		void SetDisplayName(IntPtr name, IntPtr context);
		void GetIconPath(out IntPtr path);
		void SetIconPath(IntPtr path, IntPtr context);
		void GetGroupingParam(out Guid group);
		void SetGroupingParam(IntPtr group, IntPtr context);
		void RegisterAudioSessionNotification(IntPtr client);
		void UnregisterAudioSessionNotification(IntPtr client);
		void GetSessionIdentifier(out IntPtr id);
		void GetSessionInstanceIdentifier(out IntPtr id);
		void GetProcessId(out uint pid);
	}
	[ComImport, Guid("87CE5498-68D6-44E5-9215-6DA47EF883D8"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
	interface ISimpleAudioVolume {
		void SetMasterVolume(float level, ref Guid context);
		void GetMasterVolume(out float level);
	}
	public static class AppVolume {
		// Every audio session whose process name is part of the media app's id ("Spotify.exe", "Chrome", "SpotifyAB...!Spotify").
		static List<ISimpleAudioVolume> Find(string app) {
			var found = new List<ISimpleAudioVolume>();
			string want = (app ?? "").ToLowerInvariant();
			var devices = (IMMDeviceEnumerator) new MMDeviceEnumeratorCom();
			IMMDevice device;
			devices.GetDefaultAudioEndpoint(0, 1, out device);
			Guid iid = typeof(IAudioSessionManager2).GUID;
			object manager;
			device.Activate(ref iid, 23, IntPtr.Zero, out manager);
			IAudioSessionEnumerator sessions;
			((IAudioSessionManager2) manager).GetSessionEnumerator(out sessions);
			int count;
			sessions.GetCount(out count);
			for (int i = 0; i < count; i++) {
				IAudioSessionControl2 session;
				sessions.GetSession(i, out session);
				uint pid;
				session.GetProcessId(out pid);
				if (pid == 0) continue;
				string name;
				try { name = Process.GetProcessById((int) pid).ProcessName.ToLowerInvariant(); } catch { continue; }
				if (name.Length > 2 && want.Contains(name)) found.Add((ISimpleAudioVolume) session);
			}
			return found;
		}
		public static float Get(string app) {
			try {
				var all = Find(app);
				if (all.Count == 0) return -1;
				float level;
				all[0].GetMasterVolume(out level);
				return level;
			} catch { return -1; }
		}
		public static void Set(string app, float level) {
			try {
				Guid context = Guid.Empty;
				foreach (var v in Find(app)) v.SetMasterVolume(level, ref context);
			} catch { }
		}
	}
}
'@
} catch {
	$script:hasAppVolume = $false
	[Console]::Error.WriteLine("app volume unavailable: " + $_)
}

$asTaskGeneric = ([System.WindowsRuntimeSystemExtensions].GetMethods() | Where-Object {
	$_.Name -eq 'AsTask' -and $_.GetParameters().Count -eq 1 -and $_.GetParameters()[0].ParameterType.Name -eq 'IAsyncOperation`1'
})[0]
function Await($op, [Type] $type) {
	$task = $asTaskGeneric.MakeGenericMethod($type).Invoke($null, @($op))
	[void] $task.Wait(5000)
	$task.Result
}

try {
	[void] [Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager, Windows.Media.Control, ContentType = WindowsRuntime]
	[void] [Windows.Storage.Streams.DataReader, Windows.Storage.Streams, ContentType = WindowsRuntime]
	$manager = Await ([Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager]::RequestAsync()) `
		([Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager])
} catch {
	[Console]::Error.WriteLine("media session manager unavailable: " + $_)
	$manager = $null
}
if (-not $manager) {
	# No media session API (old Windows / stripped install): say so once and keep stdin open so the game doesn't
	# restart us every 10 s. Play/pause/skip still work through the game's media-key fallback.
	$stdout.WriteLine('unsupported')
	$stdin0 = New-Object System.IO.StreamReader ([Console]::OpenStandardInput()), $utf8
	while ($null -ne $stdin0.ReadLine()) { }
	exit 0
}
$stdout.WriteLine('ready')

# covers left behind by earlier sessions (a crash, a killed game)
Get-ChildItem -Path $env:TEMP -Filter 'velo-cover-*' -ErrorAction SilentlyContinue |
	Where-Object { $_.LastWriteTime -lt (Get-Date).AddHours(-1) } | Remove-Item -ErrorAction SilentlyContinue
$lastKey = $null
$lastProps = $null
$artPath = $null
$thumbTries = 0
$volumeAt = [DateTime]::MinValue
$volume = -1

# Covers go to a new file each time the picture changes (never rewritten in place, never deleted while the game may
# still be reading it): the game only reloads when the path changes, and a half-written or vanished file made it give up
# on that song's cover for good. The two files before the current one are kept, older ones are removed.
$artHash = $null
$artSerial = 0
$oldArt = New-Object System.Collections.Generic.List[string]
$md5 = [System.Security.Cryptography.MD5]::Create()

function Save-Thumbnail($props) {
	if (-not $props.Thumbnail) { return }
	try {
		$stream = Await ($props.Thumbnail.OpenReadAsync()) ([Windows.Storage.Streams.IRandomAccessStreamWithContentType])
		$size = [uint32] $stream.Size
		if ($size -le 0) { return }
		$reader = [Windows.Storage.Streams.DataReader]::new($stream.GetInputStreamAt(0))
		[void] (Await ($reader.LoadAsync($size)) ([uint32]))
		$bytes = New-Object byte[] $size
		$reader.ReadBytes($bytes)
		$reader.Dispose()
		$hash = [BitConverter]::ToString($script:md5.ComputeHash($bytes))
		if ($hash -eq $script:artHash -and $script:artPath -and (Test-Path $script:artPath)) { return }
		$script:artSerial++
		$path = Join-Path $env:TEMP ('velo-cover-' + $PID + '-' + $script:artSerial + '.img')
		$tmp = $path + '.part'
		[System.IO.File]::WriteAllBytes($tmp, $bytes)
		if (Test-Path $path) { Remove-Item $path -ErrorAction SilentlyContinue }
		[System.IO.File]::Move($tmp, $path)
		if ($script:artPath) { $script:oldArt.Add($script:artPath) }
		$script:artPath = $path
		$script:artHash = $hash
		while ($script:oldArt.Count -gt 2) {
			Remove-Item $script:oldArt[0] -ErrorAction SilentlyContinue
			$script:oldArt.RemoveAt(0)
		}
	} catch { }
}

function Emit {
	$session = $manager.GetCurrentSession()
	if (-not $session) {
		$stdout.WriteLine('none')
		return
	}
	$app = $session.SourceAppUserModelId
	$info = $session.GetPlaybackInfo()
	$timeline = $session.GetTimelineProperties()
	$props = $null
	try {
		$props = Await ($session.TryGetMediaPropertiesAsync()) ([Windows.Media.Control.GlobalSystemMediaTransportControlsSessionMediaProperties])
	} catch { }
	if (-not $props -or -not $props.Title) {
		$stdout.WriteLine('none')
		return
	}
	$key = "$app|$($props.Title)|$($props.Artist)"
	if ($key -ne $script:lastKey) {
		$script:lastKey = $key
		$script:thumbTries = 0
		# a new song: no cover until its own arrives (the last song's must not stay)
		if ($script:artPath) { $script:oldArt.Add($script:artPath) }
		$script:artPath = $null
		$script:artHash = $null
		Save-Thumbnail $props
	} elseif ($script:thumbTries -lt 40) {
		# Players hand the cover over late (Spotify a moment after the title) and browsers sometimes first send the
		# last song's picture or a blank one and replace it: keep looking for the first ~20 s of a song. A changed
		# picture gets a new file; an unchanged one costs one small read.
		$script:thumbTries++
		Save-Thumbnail $props
	}
	$playing = $info.PlaybackStatus -eq [Windows.Media.Control.GlobalSystemMediaTransportControlsSessionPlaybackStatus]::Playing
	$position = $timeline.Position.TotalMilliseconds
	if ($playing -and $timeline.LastUpdatedTime.Year -gt 2000) {
		$position += ([DateTimeOffset]::Now - $timeline.LastUpdatedTime).TotalMilliseconds
	}
	if (((Get-Date) - $script:volumeAt).TotalMilliseconds -gt 900) {
		$script:volume = if ($script:hasAppVolume) { [VeloMedia.AppVolume]::Get($app) } else { -1 }
		$script:volumeAt = Get-Date
	}
	$out = [ordered] @{
		player   = $app
		title    = $props.Title
		artist   = $props.Artist
		album    = $props.AlbumTitle
		art      = $script:artPath
		length   = [long] $timeline.EndTime.TotalMilliseconds
		position = [long] $position
		playing  = $playing
		volume   = [double] $script:volume
		next     = $info.Controls.IsNextEnabled
		prev     = $info.Controls.IsPreviousEnabled
		seek     = $info.Controls.IsPlaybackPositionEnabled
	}
	$stdout.WriteLine(($out | ConvertTo-Json -Compress))
}

function Run-Command([string] $line) {
	$session = $manager.GetCurrentSession()
	if (-not $session) { return }
	$parts = $line.Trim().Split(' ')
	switch ($parts[0]) {
		'toggle' { [void] (Await ($session.TryTogglePlayPauseAsync()) ([bool])) }
		'next' { [void] (Await ($session.TrySkipNextAsync()) ([bool])) }
		'prev' { [void] (Await ($session.TrySkipPreviousAsync()) ([bool])) }
		'seek' { [void] (Await ($session.TryChangePlaybackPositionAsync([long] $parts[1] * 10000)) ([bool])) }
		'vol' {
			$level = [float]::Parse($parts[1], [Globalization.CultureInfo]::InvariantCulture)
			if ($script:hasAppVolume) { [VeloMedia.AppVolume]::Set($session.SourceAppUserModelId, $level) }
			$script:volume = $level
			$script:volumeAt = Get-Date
		}
	}
}

# Not [Console]::In: on Windows PowerShell 5.1 its ReadLineAsync blocks until a line arrives, so nothing would ever
# be printed until the first command. A plain StreamReader over stdin reads in the background for real.
$stdin = New-Object System.IO.StreamReader ([Console]::OpenStandardInput()), $utf8
$pending = $stdin.ReadLineAsync()
while ($true) {
	$ran = $false
	while ($pending.IsCompleted) {
		$line = $pending.Result
		if ($null -eq $line) { exit 0 }
		try { Run-Command $line } catch { }
		$ran = $true
		$pending = $stdin.ReadLineAsync()
	}
	if ($ran) { Start-Sleep -Milliseconds 120 }
	try { Emit } catch {
		[Console]::Error.WriteLine("emit: " + $_)
		$stdout.WriteLine('none')
	}
	[void] $pending.Wait(400)
}
