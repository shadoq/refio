# Installs the self-contained Refio CLI (it ships its own Java runtime) for the current user on Windows.
#
#   irm https://raw.githubusercontent.com/shadoq/refio/main/tools/install/install.ps1 | iex
#
# Environment:
#   REFIO_VERSION      release to install, e.g. 0.0.2.3 (default: the latest release)
#   REFIO_INSTALL_DIR  where the app goes (default: %LOCALAPPDATA%\Programs\refio)
#   REFIO_ARCHIVE      install from this local zip instead of downloading (checked against REFIO_ARCHIVE.sha256 when present)
$ErrorActionPreference = 'Stop'

$repo = 'shadoq/refio'
$installDir = if ($env:REFIO_INSTALL_DIR) { $env:REFIO_INSTALL_DIR } else { Join-Path $env:LOCALAPPDATA 'Programs\refio' }

$arch = switch ($env:PROCESSOR_ARCHITECTURE) {
    'AMD64' { 'x64' }
    'ARM64' { 'arm64' }
    default { throw "refio install: unsupported CPU $($env:PROCESSOR_ARCHITECTURE)" }
}

$work = Join-Path ([System.IO.Path]::GetTempPath()) ("refio-install-" + [guid]::NewGuid())
New-Item -ItemType Directory -Path $work | Out-Null
try {
    if ($env:REFIO_ARCHIVE) {
        if (-not (Test-Path $env:REFIO_ARCHIVE)) { throw "refio install: archive not found: $($env:REFIO_ARCHIVE)" }
        $archive = $env:REFIO_ARCHIVE
        $checksumFile = "$archive.sha256"
    } else {
        $version = $env:REFIO_VERSION
        if (-not $version) {
            $latest = Invoke-RestMethod "https://api.github.com/repos/$repo/releases/latest"
            $version = $latest.tag_name -replace '^v', ''
        }
        $name = "refio-$version-windows-$arch.zip"
        $base = "https://github.com/$repo/releases/download/v$version"
        Write-Host "Downloading $name"
        $archive = Join-Path $work $name
        $checksumFile = "$archive.sha256"
        Invoke-WebRequest -UseBasicParsing -Uri "$base/$name" -OutFile $archive
        Invoke-WebRequest -UseBasicParsing -Uri "$base/$name.sha256" -OutFile $checksumFile
    }

    if (Test-Path $checksumFile) {
        $expected = ((Get-Content $checksumFile -Raw).Trim() -split '\s+')[0].ToLower()
        $actual = (Get-FileHash -Algorithm SHA256 $archive).Hash.ToLower()
        if ($expected -ne $actual) { throw "refio install: checksum mismatch: expected $expected, got $actual" }
    } elseif (-not $env:REFIO_ARCHIVE) {
        throw 'refio install: missing checksum file'
    } else {
        Write-Host "No $checksumFile next to the archive, installing without a checksum check"
    }

    $unpacked = Join-Path $work 'unpacked'
    Expand-Archive -Path $archive -DestinationPath $unpacked
    $app = Get-ChildItem -Path $unpacked -Directory -Filter 'refio-*' | Select-Object -First 1
    if (-not $app -or -not (Test-Path (Join-Path $app.FullName 'bin\refio.cmd'))) {
        throw 'refio install: the archive does not contain refio-*\bin\refio.cmd'
    }

    # Replace the previous install as a whole so no stale jars stay behind.
    if (Test-Path $installDir) { Remove-Item -Recurse -Force $installDir }
    New-Item -ItemType Directory -Path (Split-Path $installDir) -Force | Out-Null
    Move-Item $app.FullName $installDir

    $binDir = Join-Path $installDir 'bin'
    $userPath = [Environment]::GetEnvironmentVariable('Path', 'User')
    $parts = @()
    if ($userPath) { $parts = $userPath -split ';' | Where-Object { $_ } }
    if ($parts -notcontains $binDir) {
        [Environment]::SetEnvironmentVariable('Path', (($parts + $binDir) -join ';'), 'User')
        Write-Host "Added $binDir to your user PATH; open a new terminal to use 'refio'."
    }
    Write-Host "Refio installed in $installDir"
} finally {
    Remove-Item -Recurse -Force $work -ErrorAction SilentlyContinue
}
