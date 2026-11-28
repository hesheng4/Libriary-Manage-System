(function () {
    'use strict';

    var $ = function (id) { return document.getElementById(id); };
    var state = { page: 1, size: 10, books: [] };

    function errorText(error) {
        if (error && error.body && error.body.message) return error.body.message;
        return (error && error.message) || '请求失败，请稍后重试';
    }

    function resetOptions(select) {
        while (select.options.length > 1) select.remove(1);
    }

    function fillSelect(select, categories) {
        resetOptions(select);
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
            fillSelect($('category-filter'), categories);
            fillSelect($('book-category'), categories);
        }).catch(function (error) {
            CatalogUI.showMessage($('page-message'), '分类加载失败：' + errorText(error), 'error');
        });
    }

    function render(data) {
        state.books = data.items || [];
        state.page = Number(data.page || 1);
        if (!state.books.length) {
            $('book-rows').innerHTML = '';
            $('empty-state').hidden = false;
            $('result-count').textContent = '0';
            CatalogUI.renderPagination($('pagination'), data, function () {});
            return;
        }
        $('empty-state').hidden = true;
        $('result-count').textContent = data.total;
        var html = '';
        state.books.forEach(function (book) {
            var available = Number(book.availableCopies || 0);
            var total = Number(book.totalCopies || 0);
            html += '<tr>'
                + '<td class="title-cell"><span class="title-link">' + CatalogUI.escapeHtml(book.title) + '</span>'
                + '<span class="sub">ISBN ' + CatalogUI.escapeHtml(book.isbn || '—') + ' · ' + CatalogUI.escapeHtml(book.author || '佚名') + '</span></td>'
                + '<td>' + (book.categoryName ? '<span class="badge">' + CatalogUI.escapeHtml(book.categoryName) + '</span>' : '<span class="muted-cell">未分类</span>') + '</td>'
                + '<td><span class="copy-badge ' + (available > 0 ? '' : 'none') + '">' + available + ' / ' + total + '</span></td>'
                + '<td class="hide-sm muted-cell">' + CatalogUI.escapeHtml(book.addDate || '—') + '</td>'
                + '<td class="ops"><button class="btn btn-ghost" type="button" data-edit="' + CatalogUI.escapeHtml(book.bookId) + '">编辑</button>'
                + '<button class="btn btn-ghost btn-danger" type="button" data-delete="' + CatalogUI.escapeHtml(book.bookId) + '">删除</button></td>'
                + '</tr>';
        });
        $('book-rows').innerHTML = html;
        CatalogUI.renderPagination($('pagination'), data, function (target) {
            state.page = target;
            loadBooks();
        });
    }

    function loadBooks() {
        $('book-rows').innerHTML = '<tr><td colspan="5" class="muted-cell">正在加载…</td></tr>';
        var params = {
            page: state.page,
            size: state.size,
            keyword: $('keyword').value.trim(),
            categoryId: $('category-filter').value
        };
        LibraryApi.get('/books' + CatalogUI.queryString(params)).then(function (response) {
            render((response && response.data) || { items: [], page: 1, total: 0, totalPages: 0 });
        }).catch(function (error) {
            $('book-rows').innerHTML = '';
            CatalogUI.showMessage($('page-message'), '图书加载失败：' + errorText(error), 'error');
        });
    }

    function findBook(bookId) {
        for (var i = 0; i < state.books.length; i++) {
            if (String(state.books[i].bookId) === String(bookId)) return state.books[i];
        }
        return null;
    }

    function openCreate() {
        $('book-form').reset();
        $('book-id').value = '';
        $('book-total').value = '1';
        $('book-modal-title').textContent = '新增图书';
        $('available-hint').textContent = '新增后可借册数等于总册数。';
        $('modal-message').className = 'inline-alert';
        CatalogUI.openModal('book-modal');
        $('book-title').focus();
    }

    function openEdit(bookId) {
        var book = findBook(bookId);
        if (!book) return;
        $('book-form').reset();
        $('book-id').value = book.bookId;
        $('book-title').value = book.title || '';
        $('book-author').value = book.author || '';
        $('book-isbn').value = book.isbn || '';
        $('book-category').value = book.categoryId || '';
        $('book-total').value = book.totalCopies == null ? 0 : book.totalCopies;
        $('book-publisher').value = book.publisher || '';
        $('book-publish-date').value = book.publishDate || '';
        $('book-modal-title').textContent = '编辑图书';
        $('available-hint').textContent = '当前可借 ' + Number(book.availableCopies || 0) + ' 册；调整总册数会同步增减可借册数。';
        $('modal-message').className = 'inline-alert';
        CatalogUI.openModal('book-modal');
    }

    function submitForm(event) {
        event.preventDefault();
        var bookId = $('book-id').value;
        var total = Number($('book-total').value);
        if (!$('book-title').value.trim()) {
            CatalogUI.showMessage($('modal-message'), '请填写书名', 'error');
            return;
        }
        if (!isFinite(total) || total < 0 || total > 100000 || Math.floor(total) !== total) {
            CatalogUI.showMessage($('modal-message'), '总册数必须是 0–100000 的整数', 'error');
            return;
        }
        var payload = {
            title: $('book-title').value.trim(),
            author: $('book-author').value.trim() || null,
            isbn: $('book-isbn').value.trim() || null,
            categoryId: $('book-category').value || null,
            totalCopies: total,
            publisher: $('book-publisher').value.trim() || null,
            publishDate: $('book-publish-date').value.trim() || null
        };
        var button = $('book-submit');
        button.disabled = true;
        var task = bookId ? LibraryApi.patch('/books/' + encodeURIComponent(bookId), payload) : LibraryApi.post('/books', payload);
        task.then(function (response) {
            CatalogUI.closeModal('book-modal');
            CatalogUI.showMessage($('page-message'), (response && response.message) || '保存成功', 'ok');
            if (!bookId) state.page = 1;
            loadBooks();
        }).catch(function (error) {
            CatalogUI.showMessage($('modal-message'), errorText(error), 'error');
        }).finally(function () {
            button.disabled = false;
        });
    }

    function deleteBook(bookId) {
        var book = findBook(bookId);
        var title = book ? book.title : '该图书';
        if (!window.confirm('确定删除《' + title + '》吗？\n存在借阅历史的图书不能物理删除。')) return;
        LibraryApi.del('/books/' + encodeURIComponent(bookId)).then(function () {
            CatalogUI.showMessage($('page-message'), '图书已删除', 'ok');
            loadBooks();
        }).catch(function (error) {
            CatalogUI.showMessage($('page-message'), errorText(error), 'error');
        });
    }

    $('filter-form').addEventListener('submit', function (event) {
        event.preventDefault();
        state.page = 1;
        loadBooks();
    });
    $('btn-add').addEventListener('click', openCreate);
    $('book-form').addEventListener('submit', submitForm);
    document.querySelectorAll('[data-close-modal]').forEach(function (button) {
        button.addEventListener('click', function () { CatalogUI.closeModal('book-modal'); });
    });
    $('book-rows').addEventListener('click', function (event) {
        var edit = event.target.getAttribute('data-edit');
        var remove = event.target.getAttribute('data-delete');
        if (edit) openEdit(edit);
        if (remove) deleteBook(remove);
    });

    CatalogUI.initSession({ requireAdmin: true, loginUrl: '../login.html', homeUrl: '../index.html', messageBox: 'page-message' })
        .then(function (user) {
            if (!user) return;
            loadCategories().then(loadBooks);
        });
})();
