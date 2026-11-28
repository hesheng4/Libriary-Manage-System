(function () {
    'use strict';

    var $ = function (id) { return document.getElementById(id); };
    var state = { page: 1, size: 12, mode: 'normal' };

    function errorText(error) {
        if (error && error.body && error.body.message) return error.body.message;
        return (error && error.message) || '请求失败，请稍后重试';
    }

    function categoryOptions(select, categories) {
        categories.forEach(function (category) {
            var option = document.createElement('option');
            option.value = category.categoryId;
            option.textContent = (category.level > 1 ? '— ' : '') + category.categoryName;
            select.appendChild(option);
        });
    }

    function loadCategories() {
        return LibraryApi.get('/categories').then(function (response) {
            var categories = (response && response.data) || [];
            categoryOptions($('category-filter'), categories);
            categoryOptions($('adv-category'), categories);
        }).catch(function (error) {
            CatalogUI.showMessage($('page-message'), '分类加载失败：' + errorText(error), 'error');
        });
    }

    function renderRows(items) {
        var tbody = $('book-rows');
        if (!items.length) {
            tbody.innerHTML = '';
            $('empty-state').hidden = false;
            return;
        }
        $('empty-state').hidden = true;
        var html = '';
        items.forEach(function (book) {
            var available = Number(book.availableCopies || 0);
            var total = Number(book.totalCopies || 0);
            var stockClass = available > 0 ? 'copy-badge' : 'copy-badge none';
            var publisher = [book.publisher, book.publishDate].filter(Boolean).join(' · ') || '—';
            html += '<tr>'
                + '<td class="title-cell"><a class="title-link" href="book-detail.html?bookId=' + encodeURIComponent(book.bookId) + '">'
                + CatalogUI.escapeHtml(book.title) + '</a>'
                + '<span class="sub">ISBN ' + CatalogUI.escapeHtml(book.isbn || '—') + ' · ' + CatalogUI.escapeHtml(book.author || '佚名') + '</span></td>'
                + '<td>' + (book.categoryName ? '<span class="badge">' + CatalogUI.escapeHtml(book.categoryName) + '</span>' : '<span class="muted-cell">未分类</span>') + '</td>'
                + '<td><span class="' + stockClass + '">' + available + ' / ' + total + '</span></td>'
                + '<td class="hide-sm muted-cell">' + CatalogUI.escapeHtml(publisher) + '</td>'
                + '<td class="ops"><a class="btn btn-primary" href="book-detail.html?bookId=' + encodeURIComponent(book.bookId) + '">详情</a></td>'
                + '</tr>';
        });
        tbody.innerHTML = html;
    }

    function load() {
        var params = { page: state.page, size: state.size };
        if (state.mode === 'advanced') {
            params.title = $('adv-title').value.trim();
            params.author = $('adv-author').value.trim();
            params.publisher = $('adv-publisher').value.trim();
            params.isbn = $('adv-isbn').value.trim();
            params.categoryId = $('adv-category').value;
        } else {
            params.keyword = $('keyword').value.trim();
            params.categoryId = $('category-filter').value;
            params.sort = $('sort').value;
        }
        var path = state.mode === 'advanced' ? '/books/search' : '/books';
        $('book-rows').innerHTML = '<tr><td colspan="5" class="muted-cell">正在加载馆藏…</td></tr>';
        LibraryApi.get(path + CatalogUI.queryString(params)).then(function (response) {
            var data = (response && response.data) || { items: [], total: 0 };
            state.page = Number(data.page || 1);
            renderRows(data.items || []);
            $('result-count').textContent = data.total + ' 种';
            $('result-mode').textContent = state.mode === 'advanced' ? '高级检索结果' : '关键词检索';
            CatalogUI.renderPagination($('pagination'), data, function (target) {
                state.page = target;
                load();
            });
        }).catch(function (error) {
            $('book-rows').innerHTML = '';
            CatalogUI.showMessage($('page-message'), '馆藏加载失败：' + errorText(error), 'error');
        });
    }

    $('search-form').addEventListener('submit', function (event) {
        event.preventDefault();
        state.mode = 'normal';
        state.page = 1;
        load();
    });

    $('advanced-panel').addEventListener('submit', function (event) {
        event.preventDefault();
        state.mode = 'advanced';
        state.page = 1;
        load();
    });

    $('advanced-toggle').addEventListener('click', function () {
        var panel = $('advanced-panel');
        var shown = panel.classList.toggle('show');
        $('advanced-toggle').setAttribute('aria-expanded', shown ? 'true' : 'false');
    });

    $('advanced-reset').addEventListener('click', function () {
        $('advanced-panel').reset();
        $('advanced-panel').classList.remove('show');
        $('advanced-toggle').setAttribute('aria-expanded', 'false');
        state.mode = 'normal';
        state.page = 1;
        load();
    });

    CatalogUI.initSession({ loginUrl: 'login.html', homeUrl: 'index.html' });
    loadCategories().then(load);
})();
