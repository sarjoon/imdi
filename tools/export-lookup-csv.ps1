param(
    [string]$Catalog = (Join-Path $PSScriptRoot '../src/main/resources/mappings/bloomberg/catalog.json'),
    [string]$Output = (Join-Path $PSScriptRoot '../config/lookups.csv')
)
$ErrorActionPreference = 'Stop'
$document = Get-Content -Raw -LiteralPath $Catalog | ConvertFrom-Json
if (!$document.lookups -or $document.lookups.Count -eq 0) { throw 'Catalog contains no lookup entries' }
$rows = @($document.lookups | ForEach-Object {
    [pscustomobject][ordered]@{table=[string]$_.table;input=[string]$_.input;output=[string]$_.output}
})
$target = [IO.Path]::GetFullPath($Output)
[IO.Directory]::CreateDirectory([IO.Path]::GetDirectoryName($target)) | Out-Null
[IO.File]::WriteAllLines($target, @($rows | ConvertTo-Csv -NoTypeInformation), [Text.UTF8Encoding]::new($false))
"Exported $($rows.Count) lookup entries to $target"
