param(
    [Parameter(Mandatory=$true)][string]$Workbook,
    [switch]$FirstSheet,
    [string]$Output = (Join-Path $PSScriptRoot '../src/main/resources/mappings/bloomberg/catalog.json')
)
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.IO.Compression.FileSystem
$archive = [IO.Compression.ZipFile]::OpenRead((Resolve-Path -LiteralPath $Workbook))
function Read-Part([string]$name) {
    $reader = [IO.StreamReader]::new($archive.GetEntry($name).Open())
    try { return [xml]$reader.ReadToEnd() } finally { $reader.Dispose() }
}
try {
    $shared = Read-Part 'xl/sharedStrings.xml'
    $strings = @($shared.sst.si | ForEach-Object { $_.InnerText })
    function Read-Rows([int]$sheet) {
        $xml = Read-Part "xl/worksheets/sheet$sheet.xml"
        foreach ($row in $xml.worksheet.sheetData.row) {
            $values = @{row=[int]$row.r}
            foreach ($cell in $row.c) {
                $column = $cell.r -replace '\d',''
                $value = if ($cell.t -eq 's') { $strings[[int]$cell.v] } elseif ($cell.t -eq 'inlineStr') { $cell.is.InnerText } else { [string]$cell.v }
                $values[$column] = $value
            }
            $values
        }
    }
    $sheetNumber = if ($FirstSheet) { 1 } else { 2 }
    $rules = @(foreach ($row in Read-Rows $sheetNumber) {
        if ($row.row -eq 1) { continue }
        if ($FirstSheet) {
            if (!$row.C -or !$row.B -or !$row.D) { continue }
            $row = @{row=$row.row; C=$row.C; D=$row.B; E=$row.D; F=$row.E; G=$row.H;
                H=$row.I; I=$row.J; J=$row.K; K=$row.L; L=$row.M; M=$row.N; O=$row.O;
                R=$row.P; S=$row.Q; U=$row.R}
        }
        $status = if ($row.U -match 'TBD|Unresolved' -or $row.R -eq 'TBD' -or $row.S -eq 'TBD') { 'UNRESOLVED' }
            elseif ($row.M -eq '0') { 'HELPER' }
            elseif ($row.S -match '(?i)discard|not used|not available|used in') { 'OMITTED' }
            elseif ($row.R -match '^[A-Za-z_][A-Za-z_0-9]*$' -and $row.S -match '^[A-Za-z_][A-Za-z_0-9.]*$') { 'MAPPED' }
            else { 'UNRESOLVED' }
        # FILE mode resolves identifiers through the configured SELECT, as shown by the sample instr column.
        if ($FirstSheet -and $row.E -eq 'identifier' -and $row.F -eq '1') { $status = 'MAPPED' }
        [ordered]@{
            row=$row.row; batch=$row.C; dataset=$row.D; field=$row.E; source=$row.F;
            format=$row.G; default=$row.H; lookup=$row.I; bulkNumber=$row.J;
            bulkFormat=$row.K; udf=$row.L; range=$row.M; split=$row.N; rank=$row.O;
            entity=$row.R; attribute=$row.S; rule=$row.U; status=$status
        }
    })
    $lookups = @(foreach ($row in Read-Rows 4) {
        if ($row.row -gt 1 -and $row.A -and $row.B -ne $null -and $row.C -ne $null) {
            [ordered]@{row=$row.row;table=$row.A;input=[string]$row.B;output=[string]$row.C;description=$row.D}
        }
    })
    $formats = @(foreach ($row in Read-Rows 5) { [ordered]@{code=$row.B;name=$row.C;description=$row.D} })
    $catalog = [ordered]@{
        source=[ordered]@{file=[IO.Path]::GetFileName($Workbook);sha256=(Get-FileHash -LiteralPath $Workbook -Algorithm SHA256).Hash;rulesSheet=$(if ($FirstSheet) {'Main'} else {'MAIN_TBL'});lookupSheet='A.1 Lookuptable';formatSheet='A.2 FieldDefinitionFormat'}
        rules=$rules;lookups=$lookups;formats=$formats
    }
    $fullOutput = [IO.Path]::GetFullPath($Output)
    [IO.Directory]::CreateDirectory([IO.Path]::GetDirectoryName($fullOutput)) | Out-Null
    [IO.File]::WriteAllText($fullOutput, ($catalog | ConvertTo-Json -Depth 12), [Text.UTF8Encoding]::new($false))
    "Imported $($rules.Count) rules and $($lookups.Count) lookup rows."
    $rules | ForEach-Object { [pscustomobject]$_ } | Group-Object status | Select-Object Name,Count | Format-Table -AutoSize
} finally { $archive.Dispose() }
