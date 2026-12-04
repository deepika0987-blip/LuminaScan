package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CompareArrows
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.model.DocumentSummary
import com.example.engine.analysis.CrossDocMatchReport
import com.example.engine.analysis.DocumentAnalysisReport
import com.example.engine.analysis.SearchMatchHit
import com.example.engine.analysis.SearchMatchMode
import com.example.ui.theme.ErrorCrimson
import com.example.ui.theme.LocalOcrColors
import com.example.ui.theme.VerifiedGreen

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DocumentAnalysisScreen(
    initialDocId: String?,
    documents: List<DocumentSummary>,
    report: DocumentAnalysisReport?,
    isAnalyzing: Boolean,
    onAnalyzeLibraryDoc: (String) -> Unit,
    onAnalyzeExternalFile: (Uri) -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedDocId by remember(initialDocId) { mutableStateOf(initialDocId ?: documents.firstOrNull()?.id) }

    LaunchedEffect(selectedDocId) {
        if (selectedDocId != null && report == null) {
            onAnalyzeLibraryDoc(selectedDocId!!)
        }
    }

    val filePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onAnalyzeExternalFile(uri)
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text("Document & File Analysis", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(4.dp))
            Text(
                "Categorize, score, extract entities, and run calibrated Yes/No readiness checks on library scans or any local file.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        item {
            FilledTonalButton(
                onClick = {
                    filePicker.launch(arrayOf("application/pdf", "text/plain", "text/csv", "application/json", "text/*"))
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("analyze_external_file_button")
            ) {
                Icon(Icons.Default.FolderOpen, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Analyze Any Local File (PDF, TXT, CSV, JSON, MD)")
            }
        }

        if (documents.isNotEmpty()) {
            item {
                Text("Or pick from Library", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(documents, key = { it.id }) { doc ->
                        FilterChip(
                            selected = selectedDocId == doc.id,
                            onClick = {
                                selectedDocId = doc.id
                                onAnalyzeLibraryDoc(doc.id)
                            },
                            label = { Text(doc.title, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        )
                    }
                }
            }
        }

        if (isAnalyzing) {
            item {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }

        if (report == null && !isAnalyzing) {
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Default.Analytics, contentDescription = null, modifier = Modifier.size(40.dp), tint = MaterialTheme.colorScheme.primary)
                        Text("Select a Library Document or External File", style = MaterialTheme.typography.titleMedium)
                        Text("Scores, entity extraction, and decision checks will appear here.", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }

        report?.let { rep ->
            item {
                ElevatedCard(shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(rep.title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                AssistChip(onClick = {}, label = { Text(rep.category) })
                            }
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer,
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Text("${rep.overallScore}", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)
                                    Text("SCORE", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }

                        ScoreBar("OCR Integrity", rep.ocrIntegrityScore)
                        ScoreBar("Image / Source Quality", rep.qualityScore)
                        ScoreBar("Structure & Layout", rep.structureScore)

                        Text(
                            "${rep.wordCount} words • ${rep.lineCount} lines • ~${rep.estimatedReadMinutes} min read • Latin ${rep.latinPercent}% / Hindi ${rep.devanagariPercent}%",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            item {
                Card(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Sort, Score & Decision Checks", style = MaterialTheme.typography.titleMedium)
                        rep.decisionChecks.forEach { check ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    if (check.passed) Icons.Default.CheckCircle else Icons.Default.Cancel,
                                    contentDescription = if (check.passed) "Yes" else "No",
                                    tint = if (check.passed) VerifiedGreen else ErrorCrimson,
                                    modifier = Modifier.size(20.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        "${check.title}: ${if (check.passed) "YES" else "NO"}",
                                        style = MaterialTheme.typography.titleSmall
                                    )
                                    Text(check.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }

            item {
                Card(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Extracted Entities & Outline", style = MaterialTheme.typography.titleMedium)
                        EntityGroup("Currency / Amounts", rep.currencyAmounts)
                        EntityGroup("Dates", rep.dates)
                        EntityGroup("Emails", rep.emails)
                        EntityGroup("Phones", rep.phones)
                        EntityGroup("URLs", rep.urls)
                        EntityGroup("Detected Headings", rep.headings)

                        if (rep.topKeywords.isNotEmpty()) {
                            Text("Top Keywords", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                rep.topKeywords.forEach { (kw, count) ->
                                    Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(8.dp)) {
                                        Text("$kw ($count)", style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SmartSearchScreen(
    documents: List<DocumentSummary>,
    query: String,
    mode: SearchMatchMode,
    hits: List<SearchMatchHit>,
    crossDocReport: CrossDocMatchReport?,
    onQueryChange: (String) -> Unit,
    onModeChange: (SearchMatchMode) -> Unit,
    onOpenMatchInStudio: (docId: String, pageIndex: Int, wordId: String?) -> Unit,
    onCompareDocs: (docIdA: String, docIdB: String) -> Unit,
    modifier: Modifier = Modifier
) {
    var activeTab by remember { mutableIntStateOf(0) } // 0 = Search & Match, 1 = Cross-Doc Compare
    var docAId by remember(documents) { mutableStateOf(documents.getOrNull(0)?.id) }
    var docBId by remember(documents) { mutableStateOf(documents.getOrNull(1)?.id ?: documents.getOrNull(0)?.id) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Smart Search & Match", style = MaterialTheme.typography.headlineMedium)

        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            SegmentedButton(
                selected = activeTab == 0,
                onClick = { activeTab = 0 },
                shape = SegmentedButtonDefaults.itemShape(0, 2)
            ) { Text("Keyword & Fuzzy Search") }
            SegmentedButton(
                selected = activeTab == 1,
                onClick = { activeTab = 1 },
                shape = SegmentedButtonDefaults.itemShape(1, 2)
            ) { Text("Compare Docs") }
        }

        if (activeTab == 0) {
            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                label = { Text("Search across all processed PDFs & scans") },
                placeholder = { Text("Enter word, Hindi term, invoice #, or phrase...") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("smart_search_input")
            )

            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(SearchMatchMode.entries) { m ->
                    FilterChip(
                        selected = mode == m,
                        onClick = { onModeChange(m) },
                        label = { Text(m.label) }
                    )
                }
            }

            if (query.isBlank()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        "Type a term to run exact + fuzzy OCR matching across ${documents.size} document(s).",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else if (hits.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("No matches found for \"$query\".", style = MaterialTheme.typography.bodyMedium)
                }
            } else {
                Text("${hits.size} match(es) ranked by relevance", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                LazyColumn(
                    contentPadding = PaddingValues(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(hits, key = { it.id }) { hit ->
                        ElevatedCard(
                            onClick = { onOpenMatchInStudio(hit.documentId, hit.pageIndex, hit.matchedWordId) },
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(hit.documentTitle, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                    Surface(
                                        color = LocalOcrColors.current.verifiedContainer,
                                        shape = RoundedCornerShape(8.dp)
                                    ) {
                                        Text(
                                            "${hit.matchScore}% • ${hit.matchTypeLabel}",
                                            color = LocalOcrColors.current.verifiedText,
                                            style = MaterialTheme.typography.labelSmall,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                        )
                                    }
                                }
                                Text(hit.snippet, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        "Page ${hit.pageIndex + 1} • Line ${hit.lineIndex + 1} • Matched: ${hit.matchedTerms.joinToString(", ")}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "Open match", modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            }
        } else {
            // Cross-Document Match & Similarity
            if (documents.size < 2) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("Process at least 2 documents to compare & match them.", style = MaterialTheme.typography.bodyMedium)
                }
            } else {
                Text("Document A", style = MaterialTheme.typography.labelMedium)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(documents, key = { "a_${it.id}" }) { doc ->
                        FilterChip(selected = docAId == doc.id, onClick = { docAId = doc.id }, label = { Text(doc.title) })
                    }
                }
                Text("Document B", style = MaterialTheme.typography.labelMedium)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(documents, key = { "b_${it.id}" }) { doc ->
                        FilterChip(selected = docBId == doc.id, onClick = { docBId = doc.id }, label = { Text(doc.title) })
                    }
                }
                Button(
                    onClick = { if (docAId != null && docBId != null) onCompareDocs(docAId!!, docBId!!) },
                    modifier = Modifier.fillMaxWidth().testTag("run_doc_compare_button")
                ) {
                    Icon(Icons.Default.CompareArrows, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Match & Compare Documents")
                }

                crossDocReport?.let { rep ->
                    ElevatedCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("${rep.similarityPercent}% Similarity • ${rep.verdict}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            LinearProgressIndicator(progress = { rep.similarityPercent / 100f }, modifier = Modifier.fillMaxWidth())
                            Text("Shared Keywords (${rep.sharedKeywords.size}): ${rep.sharedKeywords.joinToString(", ").ifBlank { "None" }}", style = MaterialTheme.typography.bodySmall)
                            Text("Unique to ${rep.docATitle}: ${rep.onlyInAKeywords.joinToString(", ").ifBlank { "None" }}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("Unique to ${rep.docBTitle}: ${rep.onlyInBKeywords.joinToString(", ").ifBlank { "None" }}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ScoreBar(label: String, score: Int) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodySmall)
            Text("$score/100", style = MaterialTheme.typography.labelMedium)
        }
        LinearProgressIndicator(progress = { (score / 100f).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EntityGroup(title: String, values: List<String>) {
    if (values.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            values.forEach { v ->
                Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(8.dp)) {
                    Text(v, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                }
            }
        }
    }
}
