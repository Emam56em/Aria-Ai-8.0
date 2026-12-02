package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Rule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.DecideSearchUiState
import com.example.model.DecisionRecord
import com.example.model.DocAudioAnalysisUiState
import com.example.model.ImageStudioUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun ImageStudioSection(
    state: ImageStudioUiState,
    onPromptChange: (String) -> Unit,
    onAspectRatioChange: (String) -> Unit,
    onSourceImageSelected: (Bitmap?) -> Unit,
    onGenerateClick: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val bmp = decodeBitmapSafely(context, uri)
                if (bmp != null) {
                    onSourceImageSelected(bmp)
                } else {
                    Toast.makeText(context, "Could not load selected image", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        shape = RoundedCornerShape(22.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Create & Edit Images • ছবি তৈরি ও এডিট",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )

            OutlinedTextField(
                value = state.prompt,
                onValueChange = onPromptChange,
                label = { Text("ছবির বর্ণনা বা এডিট নির্দেশনা / Image prompt") },
                minLines = 2,
                maxLines = 4,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("image_prompt_input")
            )

            Text("Aspect Ratio", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("1:1", "16:9", "9:16", "4:3").forEach { ratio ->
                    FilterChip(
                        selected = state.aspectRatioKey == ratio,
                        onClick = { onAspectRatioChange(ratio) },
                        label = { Text(ratio) }
                    )
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedButton(
                    onClick = {
                        photoPickerLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.AddPhotoAlternate, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(
                        if (state.sourceImageBitmap == null) "ছবি যোগ করুন (Edit)" else "Change Photo"
                    )
                }
                if (state.sourceImageBitmap != null) {
                    IconButton(onClick = { onSourceImageSelected(null) }) {
                        Icon(Icons.Rounded.Close, contentDescription = "Remove reference photo")
                    }
                }
            }

            if (state.sourceImageBitmap != null) {
                Image(
                    bitmap = state.sourceImageBitmap.asImageBitmap(),
                    contentDescription = "Selected image to edit",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(150.dp)
                        .clip(RoundedCornerShape(14.dp))
                )
            }

            Button(
                onClick = onGenerateClick,
                enabled = !state.isGenerating && state.prompt.isNotBlank(),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("generate_image_button")
            ) {
                if (state.isGenerating) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("তৈরি হচ্ছে... / Generating...")
                } else {
                    Icon(Icons.Rounded.AutoAwesome, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(if (state.sourceImageBitmap != null) "Edit Image" else "Generate Image")
                }
            }

            if (!state.errorMessage.isNullOrBlank()) {
                Text(
                    text = state.errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }

    if (state.generatedBitmap != null) {
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            shape = RoundedCornerShape(22.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Image(
                    bitmap = state.generatedBitmap.asImageBitmap(),
                    contentDescription = "Generated AI image",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                )
                if (state.generatedCaption.isNotBlank()) {
                    Text(
                        text = state.generatedCaption,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                OutlinedButton(
                    onClick = {
                        scope.launch {
                            val ok = saveBitmapToGallery(context, state.generatedBitmap)
                            Toast.makeText(
                                context,
                                if (ok) "গ্যালারিতে সংরক্ষিত হয়েছে / Saved to Pictures" else "Save failed",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.Download, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Save to Gallery")
                }
            }
        }
    }
}

@Composable
fun DocAudioSection(
    state: DocAudioAnalysisUiState,
    onSetAudioMode: (Boolean) -> Unit,
    onFilePicked: (fileName: String, mimeType: String, bytes: ByteArray) -> Unit,
    onInstructionChanged: (String) -> Unit,
    onAudioActionModeChanged: (String) -> Unit,
    onAnalyzeClick: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val docPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val read = readPickedUriBytes(context, uri)
                if (read != null) {
                    onFilePicked(read.first, read.second, read.third)
                } else {
                    Toast.makeText(context, "ফাইলটি পড়া যায়নি বা ২০ এমবি-র বেশি। / File unreadable or >20MB", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        shape = RoundedCornerShape(22.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Analyze Docs & Transcribe Audio",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = !state.isAudioMode,
                    onClick = { onSetAudioMode(false) },
                    leadingIcon = { Icon(Icons.Rounded.Description, null, modifier = Modifier.size(16.dp)) },
                    label = { Text("Docs & Files") }
                )
                FilterChip(
                    selected = state.isAudioMode,
                    onClick = { onSetAudioMode(true) },
                    leadingIcon = { Icon(Icons.Rounded.AudioFile, null, modifier = Modifier.size(16.dp)) },
                    label = { Text("Transcribe Audio") }
                )
            }

            OutlinedButton(
                onClick = {
                    val mimeFilter = if (state.isAudioMode) {
                        arrayOf("audio/*")
                    } else {
                        arrayOf(
                            "application/pdf",
                            "text/plain",
                            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                            "application/vnd.openxmlformats-officedocument.presentationml.presentation",
                            "image/*"
                        )
                    }
                    docPickerLauncher.launch(mimeFilter)
                },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("pick_doc_audio_button")
            ) {
                Icon(Icons.Rounded.UploadFile, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (state.selectedFileName.isNotBlank()) {
                        state.selectedFileName
                    } else if (state.isAudioMode) {
                        "অডিও ফাইল নির্বাচন করুন / Pick Audio (<=20MB)"
                    } else {
                        "PDF / ফাইল নির্বাচন করুন / Pick File (<=20MB)"
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (state.isAudioMode) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        "TRANSCRIBE" to "Transcribe",
                        "TO_BENGALI" to "To বাংলা",
                        "TO_ENGLISH" to "To English"
                    ).forEach { (key, label) ->
                        FilterChip(
                            selected = state.audioActionMode == key,
                            onClick = { onAudioActionModeChanged(key) },
                            label = { Text(label) }
                        )
                    }
                }
            } else {
                OutlinedTextField(
                    value = state.instruction,
                    onValueChange = onInstructionChanged,
                    label = { Text("কী জানতে চান বা সারাংশ কেমন চান / Question (Optional)") },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Button(
                onClick = onAnalyzeClick,
                enabled = !state.isAnalyzing && state.selectedBytes != null,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("run_doc_audio_analysis_button")
            ) {
                if (state.isAnalyzing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("বিশ্লেষণ চলছে... / Analyzing...")
                } else {
                    Text(if (state.isAudioMode) "Transcribe & Translate" else "Analyze Document")
                }
            }

            if (!state.errorMessage.isNullOrBlank()) {
                Text(
                    text = state.errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }

    if (state.resultText.isNotBlank()) {
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            shape = RoundedCornerShape(20.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Analysis Result", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    IconButton(onClick = { copyText(context, state.resultText) }) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy result")
                    }
                }
                Text(
                    text = state.resultText,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }
    }
}

@Composable
fun DecideSearchSection(
    state: DecideSearchUiState,
    savedDecisions: List<DecisionRecord>,
    onTopicChange: (String) -> Unit,
    onContextChange: (String) -> Unit,
    onEvaluateClick: () -> Unit,
    onDeleteDecision: (String) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onSmartSearchClick: () -> Unit
) {
    // Sort, Score & Decide
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        shape = RoundedCornerShape(22.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Rounded.Rule, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text(
                    text = "Sort, Score & Decide • সিদ্ধান্ত ও স্কোর",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }

            OutlinedTextField(
                value = state.decisionTopic,
                onValueChange = onTopicChange,
                label = { Text("সিদ্ধান্ত বা বিষয় লিখুন / Option or Decision Topic") },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("decision_topic_input")
            )
            OutlinedTextField(
                value = state.decisionContext,
                onValueChange = onContextChange,
                label = { Text("শর্ত বা বাজেট (ঐচ্ছিক) / Criteria & Constraints") },
                modifier = Modifier.fillMaxWidth()
            )
            Button(
                onClick = onEvaluateClick,
                enabled = !state.isScoring && state.decisionTopic.isNotBlank(),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("evaluate_decision_button")
            ) {
                if (state.isScoring) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("মূল্যায়ন হচ্ছে... / Scoring...")
                } else {
                    Icon(Icons.Rounded.CheckCircle, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Score & Decide")
                }
            }

            if (!state.decisionError.isNullOrBlank()) {
                Text(state.decisionError, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }

            state.latestDecision?.let { rec ->
                DecisionResultCard(record = rec, onDelete = null)
            }
        }
    }

    // Smart Search & Match across Memories + Chat History
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        shape = RoundedCornerShape(22.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Rounded.Search, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text(
                    text = "Smart Search & Match • স্মার্ট সার্চ",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
            OutlinedTextField(
                value = state.searchQuery,
                onValueChange = onSearchQueryChange,
                label = { Text("মেমোরি ও চ্যাটে অর্থভিত্তিক খুঁজুন / Semantic search...") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("smart_search_input")
            )
            Button(
                onClick = onSmartSearchClick,
                enabled = !state.isSearching && state.searchQuery.isNotBlank(),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("smart_search_button")
            ) {
                if (state.isSearching) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("খোঁজা হচ্ছে... / Matching...")
                } else {
                    Text("Find Best Matches")
                }
            }

            if (!state.searchError.isNullOrBlank()) {
                Text(state.searchError, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }

            state.searchMatches.forEach { match ->
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "${match.sourceType} • ${match.title}",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = "${match.score}% match",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Text(match.snippet, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        Text(
                            text = "Reason: ${match.reason}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }

    if (savedDecisions.isNotEmpty()) {
        Text(
            text = "Saved Decisions • সংরক্ষিত সিদ্ধান্ত",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold
        )
        savedDecisions.take(6).forEach { rec ->
            DecisionResultCard(record = rec, onDelete = { onDeleteDecision(rec.id) })
        }
    }
}

@Composable
private fun DecisionResultCard(
    record: DecisionRecord,
    onDelete: (() -> Unit)?
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(record.topic, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text(
                        text = "${record.verdict} • ${record.category} • Score ${record.score}/100",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                if (onDelete != null && record.id.isNotBlank()) {
                    IconButton(onClick = onDelete) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete decision")
                    }
                }
            }
            LinearProgressIndicator(
                progress = { (record.score / 100f).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(4.dp))
            )
            Text(record.summary, style = MaterialTheme.typography.bodySmall)
        }
    }
}

private suspend fun decodeBitmapSafely(context: Context, uri: Uri): Bitmap? = withContext(Dispatchers.IO) {
    runCatching {
        context.contentResolver.openInputStream(uri)?.use { stream ->
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            val bytes = stream.readBytes()
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            var sample = 1
            while (bounds.outWidth / sample > 1280 || bounds.outHeight / sample > 1280) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        }
    }.getOrNull()
}

private suspend fun readPickedUriBytes(
    context: Context,
    uri: Uri
): Triple<String, String, ByteArray>? = withContext(Dispatchers.IO) {
    runCatching {
        val resolver = context.contentResolver
        val mime = resolver.getType(uri).orEmpty().ifBlank { "application/octet-stream" }
        var name = "selected_file"
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) name = cursor.getString(idx) ?: name
            }
        }
        val bytes = resolver.openInputStream(uri)?.use { it.readBytes() } ?: return@runCatching null
        if (bytes.size > 20 * 1024 * 1024) return@runCatching null
        Triple(name, mime, bytes)
    }.getOrNull()
}

private suspend fun saveBitmapToGallery(context: Context, bitmap: Bitmap): Boolean = withContext(Dispatchers.IO) {
    runCatching {
        val filename = "AriaAI_${System.currentTimeMillis()}.png"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, filename)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/AriaAI")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return@runCatching false
        resolver.openOutputStream(uri)?.use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        } ?: return@runCatching false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        }
        true
    }.getOrDefault(false)
}

private fun copyText(context: Context, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    cm?.setPrimaryClip(ClipData.newPlainText("Aria Studio Output", text))
    Toast.makeText(context, "কপি করা হয়েছে / Copied", Toast.LENGTH_SHORT).show()
}
