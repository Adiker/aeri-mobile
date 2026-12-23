package io.github.grapedjuice.ytmrs.ui.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.grapedjuice.ytmrs.R
import io.github.grapedjuice.ytmrs.ui.AppModel
import io.github.grapedjuice.ytmrs.ui.GlassHeader
import io.github.grapedjuice.ytmrs.ui.LocalUi
import io.github.grapedjuice.ytmrs.ui.PageTitle
import io.github.grapedjuice.ytmrs.ui.SettingsPage
import io.github.grapedjuice.ytmrs.ui.Ytm
import io.github.grapedjuice.ytmrs.ui.headerScroll
import io.github.grapedjuice.ytmrs.ui.pageEndPadding
import io.github.grapedjuice.ytmrs.ui.statusTop

/** Settings and its pages, each a list under a header with Back. */
@Composable
fun SettingsScreen(page: SettingsPage, model: AppModel) {
    val ui = LocalUi.current
    val list = rememberLazyListState()
    val scrolled by remember { derivedStateOf { list.headerScroll() > 6f } }
    val collapsed by remember { derivedStateOf { list.headerScroll() > 60f } }
    val section = sections.firstOrNull { it.page == page }
    val title = stringResource(section?.title ?: R.string.settings)
    Box(Modifier.fillMaxSize()) {
        LazyColumn(state = list, modifier = Modifier.fillMaxSize(), contentPadding = pageEndPadding()) {
            item(key = "title") {
                Box(Modifier.padding(top = statusTop() + 60.dp)) { PageTitle(title) }
            }
            if (page == SettingsPage.Root) rootItems(model) else section?.let { s -> item(key = page.name) { s.content(model) } }
        }
        GlassHeader(title, scrolled, collapsed, onBack = { ui.nav.pop() }, onMore = null)
    }
}

private fun LazyListScope.rootItems(model: AppModel) {
    item(key = "root") {
        val ui = LocalUi.current
        val find = rememberTextFieldState()
        val q = find.text.toString().trim().lowercase()
        Column {
            SearchBox(find, R.string.search_settings)
            if (q.isEmpty()) AccountCard(model) { accountSection.open(ui) }
            var any = false
            for ((group, all) in sections.groupBy { it.group }) {
                if (group == null) continue
                val rows = all.map { it to it.detail(model) }.filter { (s, detail) ->
                    q.isEmpty() || listOf(ui.string(s.title), detail, s.words).any { it.lowercase().contains(q) }
                }
                if (rows.isEmpty()) continue
                any = true
                Group(stringResource(group)) {
                    rows.forEachIndexed { i, (s, detail) ->
                        if (i > 0) Divider()
                        NavRow(s.icon, stringResource(s.title), detail) { s.open(ui) }
                    }
                }
            }
            if (q.isNotEmpty() && accountSection.words.contains(q)) {
                any = true
                Group(stringResource(R.string.grp_accounts)) {
                    NavRow(accountSection.icon, stringResource(accountSection.title), accountSection.detail(model)) { accountSection.open(ui) }
                }
            }
            if (!any) {
                Text(stringResource(R.string.no_settings_match), color = Ytm.dim, fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(30.dp))
            }
        }
    }
}
