param(
    [string]$OutputPath = (Join-Path $PSScriptRoot 'Quest Framework Handbook.one')
)

$ErrorActionPreference = 'Stop'
$bookRoot = Join-Path $PSScriptRoot '..\src\main\resources\assets\quest-framework\patchouli_books\quest_framework_guide\en_us\entries'
$bookRoot = (Resolve-Path -LiteralPath $bookRoot).Path
$outputDirectory = Split-Path -Parent $OutputPath
New-Item -ItemType Directory -Force -Path $outputDirectory | Out-Null
if (Test-Path -LiteralPath $OutputPath) {
    Remove-Item -LiteralPath $OutputPath -Force
}
$notebookPath = Join-Path $outputDirectory ('OneNote Guide Build ' + [Guid]::NewGuid().ToString('N'))

function Convert-PatchouliText([string]$Text) {
    $converted = $Text
    $converted = $converted -replace '\$\(br2\)', "`n`n"
    $converted = $converted -replace '\$\(br\)', "`n"
    $converted = $converted -replace '\$\((bold|italic|command|code)\)', ''
    $converted = $converted -replace '\$\(\)', ''
    return $converted.Trim()
}

function Escape-Html([string]$Text) {
    return [System.Security.SecurityElement]::Escape($Text)
}

$categoryOrder = @('basics', 'objectives', 'world')
$entryFiles = foreach ($category in $categoryOrder) {
    Get-ChildItem -LiteralPath (Join-Path $bookRoot $category) -Filter '*.json' |
        ForEach-Object {
            $entry = Get-Content -LiteralPath $_.FullName -Raw | ConvertFrom-Json
            [pscustomobject]@{
                Category = $category
                SortNum = [int]$entry.sortnum
                Entry = $entry
            }
        } |
        Sort-Object SortNum
}

$oneNote = New-Object -ComObject OneNote.Application
try {
    $notebookId = ''
    $oneNote.OpenHierarchy($notebookPath, '', [ref]$notebookId, 1)
    $sectionId = ''
    $sectionFileName = 'Quest Framework Handbook.one'
    $sectionPath = Join-Path $notebookPath $sectionFileName
    $oneNote.OpenHierarchy($sectionFileName, $notebookId, [ref]$sectionId, 3)
	$initialHierarchy = ''
	$oneNote.GetHierarchy($sectionId, 4, [ref]$initialHierarchy)
	$initialDocument = New-Object System.Xml.XmlDocument
	$initialDocument.LoadXml($initialHierarchy)
	$initialNamespaces = New-Object System.Xml.XmlNamespaceManager($initialDocument.NameTable)
	$initialNamespaces.AddNamespace('one', 'http://schemas.microsoft.com/office/onenote/2013/onenote')
	$initialPageNode = $initialDocument.SelectSingleNode('//one:Page', $initialNamespaces)
	$initialPageId = if ($null -ne $initialPageNode) { $initialPageNode.GetAttribute('ID') } else { '' }

    foreach ($record in $entryFiles) {
        $entry = $record.Entry
        if ($initialPageId) {
            $pageId = $initialPageId
            $initialPageId = ''
        }
        else {
            $pageId = ''
            $oneNote.CreateNewPage($sectionId, [ref]$pageId, 0)
        }

        $paragraphs = New-Object System.Collections.Generic.List[string]
        foreach ($page in $entry.pages) {
            $heading = Escape-Html ([string]$page.title)
            $paragraphs.Add("<one:OE><one:T><![CDATA[<span style=`"font-family:Calibri;font-size:14pt;font-weight:bold;color:#1F4D78`">$heading</span>]]></one:T></one:OE>")

            $plainText = Convert-PatchouliText ([string]$page.text)
            foreach ($block in ($plainText -split "(`r?`n){2,}")) {
                $lines = foreach ($line in ($block -split "`r?`n")) { Escape-Html $line }
                $body = $lines -join '<br/>'
                $paragraphs.Add("<one:OE><one:T><![CDATA[<span style=`"font-family:Calibri;font-size:11pt;color:#222222`">$body</span>]]></one:T></one:OE>")
            }
        }

        $pageTitle = Escape-Html ([string]$entry.name)
        $categoryLabel = switch ($record.Category) {
            'basics' { 'Basics' }
            'objectives' { 'Objective Cookbook' }
            'world' { 'World and NPC Setup' }
        }
        $categoryText = Escape-Html $categoryLabel
        $pageXml = ''
        $oneNote.GetPageContent($pageId, [ref]$pageXml, 0)
        $pageDocument = New-Object System.Xml.XmlDocument
        $pageDocument.PreserveWhitespace = $true
        $pageDocument.LoadXml($pageXml)
        $namespace = 'http://schemas.microsoft.com/office/onenote/2013/onenote'
        $namespaceManager = New-Object System.Xml.XmlNamespaceManager($pageDocument.NameTable)
        $namespaceManager.AddNamespace('one', $namespace)

        $pageNode = $pageDocument.SelectSingleNode('/one:Page', $namespaceManager)
        $pageNode.SetAttribute('name', [string]$entry.name)
        $titleNode = $pageDocument.SelectSingleNode('/one:Page/one:Title/one:OE/one:T', $namespaceManager)
        $titleNode.RemoveAll()
        $titleNode.AppendChild($pageDocument.CreateCDataSection("<span style=`"font-family:Calibri;font-size:20pt;font-weight:bold;color:#0B2545`">$pageTitle</span>")) | Out-Null

        $outlineFragment = $pageDocument.CreateDocumentFragment()
        $outlineFragment.InnerXml = @"
<one:Outline xmlns:one="$namespace">
  <one:Position x="36.0" y="90.0" z="0" />
  <one:OEChildren>
    <one:OE><one:T><![CDATA[<span style="font-family:Calibri;font-size:9pt;font-weight:bold;color:#7A8795">$categoryText</span>]]></one:T></one:OE>
    $($paragraphs -join "`n    ")
  </one:OEChildren>
</one:Outline>
"@
        $pageNode.AppendChild($outlineFragment) | Out-Null
        $oneNote.UpdatePageContent($pageDocument.OuterXml)
    }
	$expectedTitles = @($entryFiles | ForEach-Object { [string]$_.Entry.name })
	$completedHierarchy = ''
	$oneNote.GetHierarchy($sectionId, 4, [ref]$completedHierarchy)
	$completedDocument = New-Object System.Xml.XmlDocument
	$completedDocument.LoadXml($completedHierarchy)
	$completedNamespaces = New-Object System.Xml.XmlNamespaceManager($completedDocument.NameTable)
	$completedNamespaces.AddNamespace('one', 'http://schemas.microsoft.com/office/onenote/2013/onenote')
	$completedDocument.SelectNodes('//one:Page', $completedNamespaces) |
		Where-Object { $_.GetAttribute('name') -notin $expectedTitles } |
		ForEach-Object { $oneNote.DeleteHierarchy($_.GetAttribute('ID')) }
    $oneNote.SyncHierarchy($notebookId)
    # Closing the temporary local notebook forces OneNote's cache to flush the
    # complete section binary before it is copied to the requested location.
    $oneNote.CloseNotebook($notebookId, $true)
    $deadline = [DateTime]::UtcNow.AddSeconds(20)
    while (-not (Test-Path -LiteralPath $sectionPath) -and [DateTime]::UtcNow -lt $deadline) {
        Start-Sleep -Milliseconds 250
    }
    if (-not (Test-Path -LiteralPath $sectionPath)) {
        throw "OneNote did not flush the generated section at $sectionPath"
    }
    Copy-Item -LiteralPath $sectionPath -Destination $OutputPath -Force
}
finally {
    [System.Runtime.InteropServices.Marshal]::FinalReleaseComObject($oneNote) | Out-Null
}

if (-not (Test-Path -LiteralPath $OutputPath)) {
    throw "OneNote did not create the package at $OutputPath"
}

# OneNote can lazily add an empty starter page while closing a newly-created
# local notebook. Reopen the portable section once and remove any page that is
# not one of the Patchouli entries.
$finalizer = New-Object -ComObject OneNote.Application
try {
	$portableSectionId = ''
	$finalizer.OpenHierarchy($OutputPath, '', [ref]$portableSectionId, 0)
	$portableHierarchy = ''
	$finalizer.GetHierarchy($portableSectionId, 4, [ref]$portableHierarchy)
	$portableDocument = New-Object System.Xml.XmlDocument
	$portableDocument.LoadXml($portableHierarchy)
	$portableNamespaces = New-Object System.Xml.XmlNamespaceManager($portableDocument.NameTable)
	$portableNamespaces.AddNamespace('one', 'http://schemas.microsoft.com/office/onenote/2013/onenote')
	$expectedTitles = @($entryFiles | ForEach-Object { [string]$_.Entry.name })
	$portableDocument.SelectNodes('//one:Page', $portableNamespaces) |
		Where-Object { $_.GetAttribute('name') -notin $expectedTitles } |
		ForEach-Object { $finalizer.DeleteHierarchy($_.GetAttribute('ID')) }
	$finalizer.SyncHierarchy($portableSectionId)
}
finally {
	[System.Runtime.InteropServices.Marshal]::FinalReleaseComObject($finalizer) | Out-Null
}

if (Test-Path -LiteralPath $notebookPath) {
    Remove-Item -LiteralPath $notebookPath -Recurse -Force -ErrorAction SilentlyContinue
}

Write-Output $OutputPath
