param([Parameter(Mandatory=$true)][string]$NotesFile)

$ErrorActionPreference = 'Stop'
Set-Location (Join-Path $PSScriptRoot '..')
if (git status --porcelain) { throw 'Commit the tested release first.' }
$sha = git rev-parse HEAD
$remote = git ls-remote origin refs/heads/main
if (!$remote -or $remote.Split()[0] -ne $sha) { throw 'Push the tested commit to main first.' }

$folder = 'app/build/outputs/apk/release'
$artifact = (Get-Content "$folder/output-metadata.json" -Raw | ConvertFrom-Json).elements[0]
$apk = "$folder/$($artifact.outputFile)"
$tag = "v$($artifact.versionName)"
if ($tag -notmatch '^v\d+\.\d+\.\d+$' -or $artifact.outputFile -ne 'app-release.apk') {
    throw 'Expected a signed release with a three-part version.'
}
$asset = "RunScore-$tag.apk"
$hash = (Get-FileHash -Algorithm SHA256 -LiteralPath $apk).Hash.ToLowerInvariant()
$body = (Get-Content -Encoding UTF8 -Raw -LiteralPath $NotesFile).Trim() + "`n`nSHA-256  `n$hash"
$api = 'https://api.github.com/repos/rommel-jz/-app/releases'
$credential = "url=https://github.com/rommel-jz/-app.git`n`n" | git credential fill | ConvertFrom-StringData
if (!$credential.password) { throw 'GitHub login required.' }
$headers = @{ Authorization="Bearer $($credential.password)"; Accept='application/vnd.github+json' }

function Send-ReleaseJson($uri, $method, $object) {
    $json = [Text.Encoding]::UTF8.GetBytes(($object | ConvertTo-Json))
    Invoke-RestMethod -Uri $uri -Headers $headers -Method $method -ContentType 'application/json; charset=utf-8' -Body $json
}

$draft = Send-ReleaseJson $api Post @{
    tag_name=$tag; target_commitish=$sha; name="RunScore $tag"; body=$body; draft=$true
}
$id = [long]$draft.id
Write-Output "Draft $id"
$upload = "https://uploads.github.com/repos/rommel-jz/-app/releases/$id/assets?name=$asset"
$uploaded = Invoke-RestMethod -Uri $upload -Headers $headers -Method Post -InFile $apk -ContentType 'application/vnd.android.package-archive'
if ($uploaded.state -ne 'uploaded' -or $uploaded.size -ne (Get-Item $apk).Length -or
    ($uploaded.digest -and $uploaded.digest -ne "sha256:$hash")) { throw 'APK verification failed.' }
$release = Send-ReleaseJson "$api/$id" Patch @{ draft=$false; make_latest='true' }
$release.html_url
$release.assets.browser_download_url
$hash
