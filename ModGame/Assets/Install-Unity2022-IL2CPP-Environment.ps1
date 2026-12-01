param(
    [string]$UnityInstallRoot = "D:\Unity",
    [string]$DownloadDir = "$env:TEMP\unity-2022-il2cpp-installers"
)

$ErrorActionPreference = "Stop"

function Assert-Admin {
    $identity = [Security.Principal.WindowsIdentity]::GetCurrent()
    $principal = New-Object Security.Principal.WindowsPrincipal($identity)
    if (-not $principal.IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)) {
        throw "Run this script from PowerShell as Administrator."
    }
}

function Download-File {
    param(
        [string]$Url,
        [string]$OutFile
    )

    if (Test-Path -LiteralPath $OutFile) {
        Write-Host "Already downloaded: $OutFile"
        return
    }

    Write-Host "Downloading $Url"
    New-Item -ItemType Directory -Force -Path (Split-Path -Parent $OutFile) | Out-Null
    Invoke-WebRequest -Uri $Url -OutFile $OutFile
}

function Install-UnityModule {
    param(
        [string]$Url,
        [string]$FileName
    )

    $installer = Join-Path $DownloadDir $FileName
    Download-File -Url $Url -OutFile $installer
    Write-Host "Installing $FileName"
    $process = Start-Process -FilePath $installer -ArgumentList "/S", "/D=$UnityInstallRoot" -Wait -PassThru
    if ($process.ExitCode -ne 0) {
        throw "$FileName failed with exit code $($process.ExitCode)."
    }
}

function Install-VSBuildTools {
    $installer = Join-Path $DownloadDir "vs_BuildTools.exe"
    Download-File -Url "https://aka.ms/vs/17/release/vs_BuildTools.exe" -OutFile $installer

    $badProgramPath = "C:\Program"
    if (Test-Path -LiteralPath $badProgramPath) {
        $badProgramItem = Get-Item -LiteralPath $badProgramPath -Force
        $looksLikeBadVsInstall = $badProgramItem.PSIsContainer -and
            ((Test-Path -LiteralPath (Join-Path $badProgramPath "VC")) -or
             (Test-Path -LiteralPath (Join-Path $badProgramPath "MSBuild")) -or
             (Test-Path -LiteralPath (Join-Path $badProgramPath "Common7")))
        if ($looksLikeBadVsInstall) {
            $backupPath = "C:\Program_BAD_VSBuildTools_" + (Get-Date -Format "yyyyMMdd_HHmmss")
            Write-Host "Renaming bad Visual Studio install path $badProgramPath to $backupPath"
            Rename-Item -LiteralPath $badProgramPath -NewName (Split-Path $backupPath -Leaf) -Force
        }
    }

    $installPath = "C:\Program Files\Microsoft Visual Studio\2022\BuildTools"
    $args = "--quiet --wait --norestart --nocache --installPath `"$installPath`" --add Microsoft.VisualStudio.Workload.VCTools --add Microsoft.VisualStudio.Component.VC.Tools.x86.x64 --add Microsoft.VisualStudio.Component.Windows11SDK.22621"

    Write-Host "Installing Visual Studio 2022 Build Tools..."
    $process = Start-Process -FilePath $installer -ArgumentList $args -Wait -PassThru
    if ($process.ExitCode -ne 0 -and $process.ExitCode -ne 3010) {
        throw "Visual Studio Build Tools failed with exit code $($process.ExitCode)."
    }
}

function Expand-ZipClean {
    param(
        [string]$ZipFile,
        [string]$Destination
    )

    if (Test-Path -LiteralPath $Destination) {
        Remove-Item -LiteralPath $Destination -Recurse -Force
    }
    New-Item -ItemType Directory -Force -Path $Destination | Out-Null
    Expand-Archive -LiteralPath $ZipFile -DestinationPath $Destination -Force
}

function Copy-DirectoryContents {
    param(
        [string]$Source,
        [string]$Destination
    )

    if (Test-Path -LiteralPath $Destination) {
        Remove-Item -LiteralPath $Destination -Recurse -Force
    }
    New-Item -ItemType Directory -Force -Path $Destination | Out-Null
    Get-ChildItem -LiteralPath $Source -Force | Copy-Item -Destination $Destination -Recurse -Force
}

function Install-AndroidDependencies {
    $unityEditorRoot = Join-Path $UnityInstallRoot "Editor"
    $androidRoot = Join-Path $unityEditorRoot "Data\PlaybackEngines\AndroidPlayer"
    $sdkRoot = Join-Path $androidRoot "SDK"
    $ndkRoot = Join-Path $androidRoot "NDK"
    $openJdkRoot = Join-Path $androidRoot "OpenJDK"

    $jdkZip = Join-Path $DownloadDir "OpenJDK11.zip"
    $cmdlineZip = Join-Path $DownloadDir "commandlinetools-win-8092744_latest.zip"

    Download-File -Url "https://api.adoptium.net/v3/binary/latest/11/ga/windows/x64/jdk/hotspot/normal/eclipse?project=jdk" -OutFile $jdkZip
    Download-File -Url "https://dl.google.com/android/repository/commandlinetools-win-8092744_latest.zip" -OutFile $cmdlineZip

    $jdkExtract = Join-Path $DownloadDir "OpenJDK11-extract"
    $cmdlineExtract = Join-Path $DownloadDir "cmdline-tools-extract"

    Write-Host "Installing OpenJDK 11..."
    Expand-ZipClean -ZipFile $jdkZip -Destination $jdkExtract
    $jdkFolder = Get-ChildItem -LiteralPath $jdkExtract -Directory | Select-Object -First 1
    if ($null -eq $jdkFolder) {
        throw "OpenJDK archive did not contain a JDK folder."
    }
    Copy-DirectoryContents -Source $jdkFolder.FullName -Destination $openJdkRoot

    Write-Host "Installing Android command-line tools..."
    Expand-ZipClean -ZipFile $cmdlineZip -Destination $cmdlineExtract
    $cmdlineSource = Get-ChildItem -LiteralPath $cmdlineExtract -Recurse -Filter "sdkmanager.bat" |
        Select-Object -First 1 |
        ForEach-Object { Split-Path (Split-Path $_.FullName -Parent) -Parent }
    if (-not $cmdlineSource) {
        throw "Could not find sdkmanager.bat inside Android command-line tools archive."
    }
    $cmdlineVersionRoot = Join-Path $sdkRoot "cmdline-tools\6.0"
    $cmdlineLatestRoot = Join-Path $sdkRoot "cmdline-tools\latest"
    Copy-DirectoryContents -Source $cmdlineSource -Destination $cmdlineVersionRoot
    Copy-DirectoryContents -Source $cmdlineSource -Destination $cmdlineLatestRoot

    $env:JAVA_HOME = $openJdkRoot
    $env:PATH = "$openJdkRoot\bin;$cmdlineLatestRoot\bin;$env:PATH"
    $sdkManager = Join-Path $cmdlineLatestRoot "bin\sdkmanager.bat"

    if (-not (Test-Path -LiteralPath $sdkManager)) {
        throw "sdkmanager.bat was not found at $sdkManager."
    }

    Write-Host "Accepting Android SDK licenses..."
    $yes = ("y`n" * 200)
    $yes | & $sdkManager --sdk_root="$sdkRoot" --licenses

    Write-Host "Installing Android SDK/NDK packages for Unity 2022.3..."
    & $sdkManager --sdk_root="$sdkRoot" "platform-tools" "platforms;android-34" "build-tools;34.0.0" "ndk;23.1.7779620" "cmake;3.22.1"
    if ($LASTEXITCODE -ne 0) {
        throw "sdkmanager failed with exit code $LASTEXITCODE."
    }

    $installedNdk = Join-Path $sdkRoot "ndk\23.1.7779620"
    if (-not (Test-Path -LiteralPath (Join-Path $installedNdk "source.properties"))) {
        throw "Android NDK 23.1.7779620 was not installed correctly."
    }

    Write-Host "Copying Android NDK r23b into Unity bundled NDK path..."
    Copy-DirectoryContents -Source $installedNdk -Destination $ndkRoot
}

function Test-Environment {
    $unityEditorRoot = Join-Path $UnityInstallRoot "Editor"
    $checks = @(
        "$unityEditorRoot\Unity.exe",
        "$unityEditorRoot\Data\il2cpp\build\deploy\il2cpp.exe",
        "$unityEditorRoot\Data\PlaybackEngines\windowsstandalonesupport\Variations\win64_player_nondevelopment_il2cpp",
        "$unityEditorRoot\Data\PlaybackEngines\AndroidPlayer\SDK\platform-tools\adb.exe",
        "$unityEditorRoot\Data\PlaybackEngines\AndroidPlayer\NDK\source.properties",
        "$unityEditorRoot\Data\PlaybackEngines\AndroidPlayer\OpenJDK\bin\java.exe",
        "$unityEditorRoot\Data\PlaybackEngines\AndroidPlayer\SDK\build-tools\34.0.0\aapt2.exe",
        "$unityEditorRoot\Data\PlaybackEngines\AndroidPlayer\SDK\platforms\android-34\android.jar",
        "$unityEditorRoot\Data\PlaybackEngines\iOSSupport\Trampoline\Unity-iPhone.xcodeproj",
        "C:\Program Files\Microsoft Visual Studio\2022\BuildTools\VC\Auxiliary\Build\vcvars64.bat"
    )

    Write-Host ""
    Write-Host "Post-install check:"
    foreach ($path in $checks) {
        if (Test-Path -LiteralPath $path) {
            Write-Host "[OK]      $path"
        } else {
            Write-Host "[MISSING] $path"
        }
    }
}

Assert-Admin

$UnityEditorRoot = Join-Path $UnityInstallRoot "Editor"
if (-not (Test-Path -LiteralPath "$UnityEditorRoot\Unity.exe")) {
    throw "Unity.exe was not found at $UnityEditorRoot. Pass -UnityInstallRoot with the folder that contains the Editor folder."
}

$changeset = "7670c08855a9"
$version = "2022.3.62f2"
$baseUrl = "https://download.unity3d.com/download_unity/$changeset/TargetSupportInstaller"

$modules = @(
    "UnitySetup-Windows-IL2CPP-Support-for-Editor-$version.exe",
    "UnitySetup-Android-Support-for-Editor-$version.exe",
    "UnitySetup-iOS-Support-for-Editor-$version.exe"
)

foreach ($module in $modules) {
    Install-UnityModule -Url "$baseUrl/$module" -FileName $module
}

Install-AndroidDependencies
Install-VSBuildTools
Test-Environment

Write-Host ""
Write-Host "Done. If Visual Studio returned 3010, restart Windows before building IL2CPP."
