param(
    [Parameter(Mandatory = $true)]
    [string]$SourceDir,

    [string]$OutputDir = ""
)

$ErrorActionPreference = "Stop"

if ([string]::IsNullOrWhiteSpace($OutputDir)) {
    $OutputDir = Join-Path $PSScriptRoot "../src/main/resources/agency-agents"
}

function Convert-ToSlug([string]$value) {
    return ($value.ToLowerInvariant() -replace '[^a-z0-9]+', '-' -replace '(^-|-$)', '')
}

function Get-FrontMatter([string]$content) {
    $result = [ordered]@{}
    if (-not $content.StartsWith("---")) {
        return $result
    }

    $normalized = $content -replace "`r`n", "`n"
    $end = $normalized.IndexOf("`n---", 3)
    if ($end -lt 0) {
        return $result
    }

    $frontMatter = $normalized.Substring(3, $end - 3)
    foreach ($line in ($frontMatter -split "`n")) {
        if ($line -match '^([A-Za-z0-9_-]+):\s*(.*)$') {
            $key = $matches[1].Trim()
            $value = $matches[2].Trim()
            if ($value.StartsWith('"') -and $value.EndsWith('"')) {
                $value = $value.Substring(1, $value.Length - 2)
            }
            $result[$key] = $value
        }
    }
    return $result
}

function Get-RelativePathCompat([string]$basePath, [string]$targetPath) {
    $base = [System.IO.Path]::GetFullPath($basePath)
    $target = [System.IO.Path]::GetFullPath($targetPath)
    if (-not $base.EndsWith([System.IO.Path]::DirectorySeparatorChar)) {
        $base = $base + [System.IO.Path]::DirectorySeparatorChar
    }
    $baseUri = [System.Uri]::new($base)
    $targetUri = [System.Uri]::new($target)
    return [System.Uri]::UnescapeDataString($baseUri.MakeRelativeUri($targetUri).ToString()).Replace('/', [System.IO.Path]::DirectorySeparatorChar)
}

$sourceFull = (Resolve-Path -LiteralPath $SourceDir).Path
$outputFull = [System.IO.Path]::GetFullPath($OutputDir)
$repoRoot = [System.IO.Path]::GetFullPath((Join-Path $PSScriptRoot ".."))
$resourcesRoot = [System.IO.Path]::GetFullPath((Join-Path $repoRoot "src/main/resources"))

if (-not $outputFull.StartsWith($resourcesRoot, [System.StringComparison]::OrdinalIgnoreCase)) {
    throw "Refusing to write outside src/main/resources: $outputFull"
}

$agentListPath = Join-Path $sourceFull "AGENT-LIST.md"
if (-not (Test-Path -LiteralPath $agentListPath)) {
    throw "AGENT-LIST.md not found in $sourceFull"
}

$markdownById = @{}
Get-ChildItem -LiteralPath $sourceFull -Recurse -File -Filter "*.md" | ForEach-Object {
    $id = [System.IO.Path]::GetFileNameWithoutExtension($_.Name)
    if (-not $markdownById.ContainsKey($id)) {
        $markdownById[$id] = $_.FullName
    }
}

$departments = New-Object System.Collections.Generic.List[object]
$agents = New-Object System.Collections.Generic.List[object]
$department = $null

foreach ($line in (Get-Content -Encoding UTF8 -LiteralPath $agentListPath)) {
    if ($line -match '^##\s+(.+?)\s+\(([^)]+)\)\s*$') {
        $zhName = $matches[1].Trim()
        $enName = $matches[2].Trim()
        if ($zhName -in @("项目概览", "统计摘要")) {
            $department = $null
            continue
        }
        $department = [ordered]@{
            id = Convert-ToSlug $enName
            name = $zhName
            englishName = $enName
            agentCount = 0
            order = $departments.Count
        }
        $departments.Add($department)
        continue
    }

    if ($null -eq $department) {
        continue
    }

    if ($line -match '^\|\s*`([^`]+)`\s*\|\s*([^|]+?)\s*\|\s*([^|]+?)\s*\|\s*([^|]+?)\s*\|$') {
        $agentId = $matches[1].Trim()
        $agentName = $matches[2].Trim()
        $description = $matches[3].Trim()
        $sourceType = $matches[4].Trim()

        if (-not $markdownById.ContainsKey($agentId)) {
            throw "Markdown file not found for agent id: $agentId"
        }

        $sourcePath = $markdownById[$agentId]
        $relativeSourcePath = (Get-RelativePathCompat $sourceFull $sourcePath).Replace('\', '/')
        $markdownPath = "markdown/$relativeSourcePath"
        $content = Get-Content -Encoding UTF8 -Raw -LiteralPath $sourcePath
        $frontMatter = Get-FrontMatter $content

        $department.agentCount = [int]$department.agentCount + 1
        $agents.Add([ordered]@{
            id = $agentId
            name = if ($frontMatter.Contains("name")) { $frontMatter["name"] } else { $agentName }
            description = if ($frontMatter.Contains("description")) { $frontMatter["description"] } else { $description }
            departmentId = $department.id
            departmentName = $department.name
            departmentEnglishName = $department.englishName
            sourceType = $sourceType
            emoji = if ($frontMatter.Contains("emoji")) { $frontMatter["emoji"] } else { "" }
            color = if ($frontMatter.Contains("color")) { $frontMatter["color"] } else { "" }
            sourcePath = $relativeSourcePath
            markdownPath = $markdownPath
            order = $agents.Count
        })
    }
}

if ($agents.Count -eq 0) {
    throw "No agents were parsed from AGENT-LIST.md"
}

if (Test-Path -LiteralPath $outputFull) {
    $resolvedOutput = (Resolve-Path -LiteralPath $outputFull).Path
    if (-not $resolvedOutput.StartsWith($resourcesRoot, [System.StringComparison]::OrdinalIgnoreCase)) {
        throw "Refusing to remove unexpected path: $resolvedOutput"
    }
    Remove-Item -LiteralPath $outputFull -Recurse -Force
}

New-Item -ItemType Directory -Path $outputFull | Out-Null
New-Item -ItemType Directory -Path (Join-Path $outputFull "markdown") | Out-Null

foreach ($agent in $agents) {
    $from = Join-Path $sourceFull $agent.sourcePath
    $to = Join-Path $outputFull $agent.markdownPath
    $toDir = Split-Path -Parent $to
    if (-not (Test-Path -LiteralPath $toDir)) {
        New-Item -ItemType Directory -Path $toDir | Out-Null
    }
    Copy-Item -LiteralPath $from -Destination $to
}

$index = [ordered]@{
    generatedAt = (Get-Date).ToUniversalTime().ToString("yyyy-MM-ddTHH:mm:ssZ")
    sourceRepo = "https://github.com/jnMetaCode/agency-agents-zh"
    sourceBranch = "main"
    agentCount = $agents.Count
    departmentCount = $departments.Count
    departments = $departments
    agents = $agents
}

$json = $index | ConvertTo-Json -Depth 8
[System.IO.File]::WriteAllText((Join-Path $outputFull "index.json"), $json, [System.Text.UTF8Encoding]::new($false))

Write-Host "Imported $($agents.Count) agents across $($departments.Count) departments into $outputFull"
