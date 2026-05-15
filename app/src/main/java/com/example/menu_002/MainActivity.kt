package com.example.menu_002

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.menu_002.ui.theme.Menu_002Theme
import java.text.NumberFormat
import java.util.Locale

private data class VisibleNode(
    val node: InventoryNode,
    val depth: Int,
    val hasChildren: Boolean
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            Menu_002Theme {
                InventoryApp()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InventoryApp() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val database = remember { InventoryDatabase(context) }
    DisposableEffect(Unit) {
        onDispose { database.close() }
    }

    var query by remember { mutableStateOf("") }
    var selectedKind by remember { mutableStateOf("all") }
    var nodes by remember { mutableStateOf(emptyList<InventoryNode>()) }
    var summary by remember { mutableStateOf(InventorySummary(0, 0, 0, 0, 0.0)) }
    var selectedNode by remember { mutableStateOf<InventoryNode?>(null) }
    var showAddDialog by remember { mutableStateOf(false) }
    var addParent by remember { mutableStateOf<InventoryNode?>(null) }
    var addAtRoot by remember { mutableStateOf(false) }
    var moveNode by remember { mutableStateOf<InventoryNode?>(null) }
    var expandedIds by remember { mutableStateOf(setOf<Long>()) }
    var reloadKey by remember { mutableStateOf(0) }

    LaunchedEffect(query, selectedKind, reloadKey) {
        nodes = database.searchNodes(query, selectedKind)
        summary = database.getSummary()
        selectedNode = selectedNode?.let { current -> nodes.firstOrNull { it.id == current.id } }
        if (expandedIds.isEmpty()) {
            expandedIds = nodes.filter { it.parentId == null }.map { it.id }.toSet()
        }
    }

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text("Inventario personal") },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = {
                    addParent = null
                    addAtRoot = true
                    showAddDialog = true
                },
                text = { Text("Agregar raiz") },
                icon = { Text("+", style = MaterialTheme.typography.titleLarge) }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            SummaryRow(summary)
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("Buscar por nombre, codigo, ruta o etiqueta") }
            )
            KindFilters(selectedKind = selectedKind, onSelected = { selectedKind = it })
            HierarchyPanel(
                nodes = nodes,
                query = query,
                selectedNodeId = selectedNode?.id,
                expandedIds = expandedIds,
                onToggleExpanded = { nodeId ->
                    expandedIds = if (nodeId in expandedIds) {
                        expandedIds - nodeId
                    } else {
                        expandedIds + nodeId
                    }
                },
                onNodeClick = { selectedNode = it },
                onAddInside = {
                    addParent = it
                    addAtRoot = false
                    showAddDialog = true
                },
                modifier = Modifier.weight(1f)
            )
        }
    }

    selectedNode?.let { node ->
        NodeDetailDialog(
            node = node,
            onDismiss = { selectedNode = null },
            onAddInside = if (node.kind == "item") {
                null
            } else {
                {
                    addParent = node
                    addAtRoot = false
                    showAddDialog = true
                    selectedNode = null
                }
            },
            onMove = {
                moveNode = node
                selectedNode = null
            }
        )
    }

    if (showAddDialog) {
        AddNodeDialog(
            database = database,
            initialParent = addParent,
            startAtRoot = addAtRoot,
            onDismiss = {
                showAddDialog = false
                addParent = null
                addAtRoot = false
            },
            onSaved = {
                showAddDialog = false
                addParent = null
                addAtRoot = false
                reloadKey++
            }
        )
    }

    moveNode?.let { node ->
        MoveNodeDialog(
            database = database,
            node = node,
            onDismiss = { moveNode = null },
            onMoved = {
                moveNode = null
                expandedIds = expandedIds + node.id
                reloadKey++
            }
        )
    }
}

@Composable
private fun SummaryRow(summary: InventorySummary) {
    val money = rememberMoneyFormatter()
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        SummaryTile("Items", summary.totalItems.toString(), Modifier.weight(1f))
        SummaryTile("Activos", summary.activeItems.toString(), Modifier.weight(1f))
        SummaryTile("Valor", money.format(summary.totalValue), Modifier.weight(1.4f))
    }
}

@Composable
private fun SummaryTile(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.height(72.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = RoundedCornerShape(8.dp)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.Center
        ) {
            Text(label, style = MaterialTheme.typography.labelMedium)
            Text(
                value,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun KindFilters(selectedKind: String, onSelected: (String) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("all" to "Todos", "place" to "Lugares", "container" to "Contenedores", "item" to "Items").forEach { (kind, label) ->
            FilterChip(
                selected = selectedKind == kind,
                onClick = { onSelected(kind) },
                label = { Text(label) }
            )
        }
    }
}

@Composable
private fun HierarchyPanel(
    nodes: List<InventoryNode>,
    query: String,
    selectedNodeId: Long?,
    expandedIds: Set<Long>,
    onToggleExpanded: (Long) -> Unit,
    onNodeClick: (InventoryNode) -> Unit,
    onAddInside: (InventoryNode) -> Unit,
    modifier: Modifier = Modifier
) {
    if (nodes.isEmpty()) {
        Box(modifier = modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Text("No hay resultados")
        }
        return
    }
    val visibleNodes = remember(nodes, query, expandedIds) {
        if (query.isBlank()) buildVisibleTree(nodes, expandedIds) else nodes.map {
            VisibleNode(node = it, depth = 0, hasChildren = nodes.any { candidate -> candidate.parentId == it.id })
        }
    }
    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item {
            Text(
                if (query.isBlank()) "Arbol de ubicaciones" else "Resultados de busqueda",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        items(visibleNodes, key = { it.node.id }) { visible ->
            NodeRow(
                visibleNode = visible,
                selected = visible.node.id == selectedNodeId,
                expanded = visible.node.id in expandedIds,
                showFullPath = query.isNotBlank(),
                onToggleExpanded = { onToggleExpanded(visible.node.id) },
                onAddInside = { onAddInside(visible.node) },
                onClick = { onNodeClick(visible.node) }
            )
        }
    }
}

@Composable
private fun NodeRow(
    visibleNode: VisibleNode,
    selected: Boolean,
    expanded: Boolean,
    showFullPath: Boolean,
    onToggleExpanded: () -> Unit,
    onAddInside: () -> Unit,
    onClick: () -> Unit
) {
    val node = visibleNode.node
    val money = rememberMoneyFormatter()
    val compactOffset = (visibleNode.depth.coerceAtMost(3) * 8).dp
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = compactOffset)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(8.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (selected) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainer
            }
        )
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            DepthRail(depth = visibleNode.depth)
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(
                    modifier = Modifier.size(40.dp),
                    enabled = visibleNode.hasChildren,
                    onClick = onToggleExpanded,
                    contentPadding = PaddingValues(0.dp)
                ) {
                    Text(
                        when {
                            !visibleNode.hasChildren -> ""
                            expanded -> "v"
                            else -> ">"
                        }
                    )
                }
                KindBadge(node.kind)
                Spacer(Modifier.size(8.dp))
                Text(
                    node.name,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                node.purchasePrice?.let {
                    Text(money.format(it), style = MaterialTheme.typography.labelLarge)
                }
                }
                if (visibleNode.depth > 3 && !showFullPath) {
                    Text(
                        "Nivel ${visibleNode.depth}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                if (showFullPath) {
                    Text(
                        node.path,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                } else if (!node.description.isNullOrBlank()) {
                    Text(
                        node.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (node.tags.isNotBlank() || node.code != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            listOfNotNull(node.code, node.tags.takeIf { it.isNotBlank() }).joinToString("  |  "),
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (node.kind != "item") {
                            TextButton(onClick = onAddInside) { Text("+ Dentro") }
                        }
                    }
                } else if (node.kind != "item") {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = onAddInside) { Text("+ Dentro") }
                    }
                }
            }
        }
    }
}

@Composable
private fun DepthRail(depth: Int) {
    val visibleBars = depth.coerceIn(0, 4)
    Row(
        modifier = Modifier.width((visibleBars.coerceAtLeast(1) * 5).dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        repeat(visibleBars) { index ->
            Box(
                modifier = Modifier
                    .width(2.dp)
                    .height(48.dp)
                    .clip(RoundedCornerShape(1.dp))
                    .background(
                        if (index == visibleBars - 1) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.outlineVariant
                        }
                    )
            )
        }
    }
}

@Composable
private fun KindBadge(kind: String) {
    val label = when (kind) {
        "place" -> "Lugar"
        "container" -> "Caja"
        else -> "Item"
    }
    AssistChip(onClick = {}, label = { Text(label) })
}

@Composable
private fun NodeDetailDialog(
    node: InventoryNode,
    onDismiss: () -> Unit,
    onAddInside: (() -> Unit)?,
    onMove: () -> Unit
) {
    val money = rememberMoneyFormatter()
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cerrar") } },
        dismissButton = {
            Row {
                TextButton(onClick = onMove) { Text("Mover") }
                onAddInside?.let {
                    TextButton(onClick = it) { Text("Agregar dentro") }
                }
            }
        },
        title = { Text(node.name) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                DetailLine("Ruta", node.path)
                DetailLine("Tipo", node.kind)
                DetailLine("Codigo", node.code ?: "Sin codigo")
                DetailLine("Estado", node.status)
                DetailLine("Cantidad", "${node.quantity} ${node.unit}")
                DetailLine("Fragil", if (node.fragile) "Si" else "No")
                DetailLine("Compra", node.acquiredOn ?: "Sin fecha")
                DetailLine("Valor", node.purchasePrice?.let { money.format(it) } ?: "Sin valor")
                if (!node.description.isNullOrBlank()) {
                    HorizontalDivider()
                    Text(node.description, style = MaterialTheme.typography.bodyMedium)
                }
                if (node.tags.isNotBlank()) {
                    Text("Etiquetas: ${node.tags}", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    )
}

@Composable
private fun DetailLine(label: String, value: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            "$label:",
            modifier = Modifier.weight(0.4f),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            value,
            modifier = Modifier.weight(0.6f),
            style = MaterialTheme.typography.bodyMedium
        )
    }
}

@Composable
private fun AddNodeDialog(
    database: InventoryDatabase,
    initialParent: InventoryNode?,
    startAtRoot: Boolean,
    onDismiss: () -> Unit,
    onSaved: () -> Unit
) {
    val containers = remember { database.getContainerOptions() }
    var selectedParent by remember { mutableStateOf(if (startAtRoot) null else initialParent ?: containers.firstOrNull()) }
    var expandedParent by remember { mutableStateOf(false) }
    var kind by remember { mutableStateOf("item") }
    var name by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var quantity by remember { mutableStateOf("1") }
    var unit by remember { mutableStateOf("unidad") }
    var price by remember { mutableStateOf("") }
    var fragile by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            Button(
                enabled = name.isNotBlank(),
                onClick = {
                    try {
                        database.addNode(
                            parentId = selectedParent?.id,
                            kind = kind,
                            code = code,
                            name = name,
                            description = description,
                            quantity = quantity.toDoubleOrNull() ?: 1.0,
                            unit = unit,
                            fragile = fragile,
                            purchasePrice = price.toDoubleOrNull()
                        )
                        onSaved()
                    } catch (ex: Exception) {
                        error = ex.message ?: "No se pudo guardar el nodo."
                    }
                }
            ) { Text("Guardar") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancelar") }
        },
        title = { Text("Nuevo nodo") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("place" to "Lugar", "container" to "Contenedor", "item" to "Item").forEach { (value, label) ->
                        FilterChip(
                            selected = kind == value,
                            onClick = { kind = value },
                            label = { Text(label) }
                        )
                    }
                }
                Box {
                    OutlinedTextField(
                        value = selectedParent?.path ?: "Sin padre",
                        onValueChange = {},
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { expandedParent = true },
                        readOnly = true,
                        label = { Text("Ubicacion") }
                    )
                    DropdownMenu(
                        expanded = expandedParent,
                        onDismissRequest = { expandedParent = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("Sin padre") },
                            onClick = {
                                selectedParent = null
                                expandedParent = false
                            }
                        )
                        containers.forEach { container ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        container.path,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                onClick = {
                                    selectedParent = container
                                    expandedParent = false
                                }
                            )
                        }
                    }
                }
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Nombre") }, singleLine = true)
                OutlinedTextField(value = code, onValueChange = { code = it }, label = { Text("Codigo unico") }, singleLine = true)
                OutlinedTextField(value = description, onValueChange = { description = it }, label = { Text("Descripcion") }, minLines = 2)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = quantity,
                        onValueChange = { quantity = it },
                        modifier = Modifier.weight(1f),
                        label = { Text("Cantidad") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = unit,
                        onValueChange = { unit = it },
                        modifier = Modifier.weight(1f),
                        label = { Text("Unidad") },
                        singleLine = true
                    )
                }
                OutlinedTextField(value = price, onValueChange = { price = it }, label = { Text("Valor compra") }, singleLine = true)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Fragil")
                    Switch(checked = fragile, onCheckedChange = { fragile = it })
                }
                error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    )
}

@Composable
private fun MoveNodeDialog(
    database: InventoryDatabase,
    node: InventoryNode,
    onDismiss: () -> Unit,
    onMoved: () -> Unit
) {
    val destinations = remember(node.id) {
        val blockedIds = database.getDescendantIds(node.id)
        database.getContainerOptions().filter { it.id !in blockedIds }
    }
    var selectedParent by remember { mutableStateOf(destinations.firstOrNull { it.id == node.parentId } ?: destinations.firstOrNull()) }
    var expandedParent by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            Button(
                onClick = {
                    try {
                        database.moveNode(node.id, selectedParent?.id, reason = "Movimiento desde la app")
                        onMoved()
                    } catch (ex: Exception) {
                        error = ex.message ?: "No se pudo mover el nodo."
                    }
                }
            ) { Text("Mover") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancelar") }
        },
        title = { Text("Mover ${node.name}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(node.path, style = MaterialTheme.typography.bodySmall)
                Box {
                    OutlinedTextField(
                        value = selectedParent?.path ?: "Sin padre",
                        onValueChange = {},
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { expandedParent = true },
                        readOnly = true,
                        label = { Text("Nueva ubicacion") }
                    )
                    DropdownMenu(expanded = expandedParent, onDismissRequest = { expandedParent = false }) {
                        DropdownMenuItem(
                            text = { Text("Sin padre") },
                            onClick = {
                                selectedParent = null
                                expandedParent = false
                            }
                        )
                        destinations.forEach { destination ->
                            DropdownMenuItem(
                                text = { Text(destination.path, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                                onClick = {
                                    selectedParent = destination
                                    expandedParent = false
                                }
                            )
                        }
                    }
                }
                error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    )
}

private fun buildVisibleTree(nodes: List<InventoryNode>, expandedIds: Set<Long>): List<VisibleNode> {
    val childrenByParent = nodes.groupBy { it.parentId }
    val result = mutableListOf<VisibleNode>()

    fun appendBranch(parentId: Long?, depth: Int) {
        childrenByParent[parentId]
            .orEmpty()
            .sortedWith(compareBy<InventoryNode> { kindSortRank(it.kind) }.thenBy { it.name.lowercase() })
            .forEach { node ->
                val hasChildren = childrenByParent[node.id].orEmpty().isNotEmpty()
                result += VisibleNode(node = node, depth = depth, hasChildren = hasChildren)
                if (hasChildren && node.id in expandedIds) {
                    appendBranch(node.id, depth + 1)
                }
            }
    }

    appendBranch(null, 0)
    return result
}

private fun kindSortRank(kind: String): Int = when (kind) {
    "place" -> 0
    "container" -> 1
    else -> 2
}

@Composable
private fun rememberMoneyFormatter(): NumberFormat =
    remember {
        NumberFormat.getCurrencyInstance(Locale("es", "CO")).apply {
            maximumFractionDigits = 0
        }
    }

@Preview(showBackground = true)
@Composable
fun InventoryPreview() {
    Menu_002Theme {
        Text("Inventario personal")
    }
}
