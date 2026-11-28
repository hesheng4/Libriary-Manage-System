(function () {
    'use strict';

    var $ = function (id) { return document.getElementById(id); };
    var state = { page: 1, size: 10, records: [] };

    function errorText(error) {
        if (error && error.body && error.body.message) return error.body.message;
        return (error && error.message) || '请求失败，请稍后重试';
    }

    function statusBadge(record) {
        if (record.status === 'RETURNED') return '<span class="badge badge-ok">已归还</span>';
        if (record.isOverdue) return '<span class="badge badge-bad">已逾期</span>';
        return '<span class="badge badge-pending">借阅中</span>';
    }

    function fineText(record) {
        var amount = Number(record.fineAmount || 0);
        return amount > 0 ? '<span class="fine-text">罚款 ¥' + amount.toFixed(2) + '</span>' : '';
    }

    function renderRows(items) {
        state.records = items || [];
        if (!state.records.length) {
            $('borrow-rows').innerHTML = '';
            $('empty-state').hidden = false;
            return;
        }
        $('empty-state').hidden = true;
        var html = '';
        state.records.forEach(function (record) {
            var canRenew = record.canRenew === true;
            var canReturn = record.canReturn === true;
            var renewButton;
            if (record.status === 'RETURNED') {
                renewButton = '';
            } else if (canRenew) {
                renewButton = '<button class="btn btn-ghost" type="button" data-renew="' + CatalogUI.escapeHtml(record.recordId) + '">续借</button>';
            } else if (record.isOverdue) {
                renewButton = '<button class="btn btn-ghost" type="button" disabled title="逾期记录不能续借">已逾期</button>';
            } else {
                renewButton = '<button class="btn btn-ghost" type="button" disabled title="每本图书只能续借一次">已续借</button>';
            }
            var returnButton = canReturn
                ? '<button class="btn btn-primary" type="button" data-return="' + CatalogUI.escapeHtml(record.recordId) + '">归还</button>'
                : '';
            html += '<tr>'
                + '<td class="title-cell"><a class="title-link" href="book-detail.html?bookId=' + encodeURIComponent(record.bookId) + '">'
                + CatalogUI.escapeHtml(record.bookTitle || '未知图书') + '</a>'
                + '<span class="sub">记录 #' + CatalogUI.escapeHtml(record.recordId) + ' · 图书 #' + CatalogUI.escapeHtml(record.bookId) + '</span></td>'
                + '<td class="date-cell">' + CatalogUI.escapeHtml(record.borrowDate || '—') + '</td>'
                + '<td class="date-cell">' + CatalogUI.escapeHtml(record.dueDate || '—')
                + (record.isOverdue ? '<span class="fine-text">已超过应还日期</span>' : '') + '</td>'
                + '<td class="date-cell hide-sm">' + (record.returnDate ? CatalogUI.escapeHtml(record.returnDate) : '<span class="return-empty">—</span>') + '</td>'
                + '<td>' + statusBadge(record)
                + '<span class="borrow-meta">续借 ' + Number(record.renewCount || 0) + ' / 1 次</span>'
                + fineText(record) + '</td>'
                + '<td class="ops">' + renewButton + returnButton + '</td>'
                + '</tr>';
        });
        $('borrow-rows').innerHTML = html;
    }

    function load() {
        var params = { status: $('status').value, page: state.page, size: state.size };
        $('borrow-rows').innerHTML = '<tr><td colspan="6" class="muted-cell">正在加载借阅记录…</td></tr>';
        LibraryApi.get('/borrows/mine' + CatalogUI.queryString(params)).then(function (response) {
            var data = (response && response.data) || { items: [], total: 0, page: 1, size: state.size, totalPages: 0 };
            state.page = Number(data.page || 1);
            renderRows(data.items || []);
            $('result-count').textContent = data.total == null ? 0 : data.total;
            CatalogUI.renderPagination($('pagination'), data, function (target) {
                state.page = target;
                load();
            });
        }).catch(function (error) {
            $('borrow-rows').innerHTML = '';
            CatalogUI.showMessage($('page-message'), '借阅记录加载失败：' + errorText(error), 'error');
        });
    }

    function act(recordId, action) {
        var record = null;
        state.records.forEach(function (item) {
            if (String(item.recordId) === String(recordId)) record = item;
        });
        if (action === 'return') {
            if (!window.confirm('确认归还《' + (record ? record.bookTitle : '该图书') + '》吗？')) return;
        }
        var button = document.querySelector('[data-' + action + '="' + recordId + '"]');
        if (button) button.disabled = true;
        LibraryApi.post('/borrows/' + encodeURIComponent(recordId) + '/' + action).then(function (response) {
            CatalogUI.showMessage($('page-message'), (response && response.message) || (action === 'return' ? '归还成功' : '续借成功'), 'ok');
            load();
        }).catch(function (error) {
            CatalogUI.showMessage($('page-message'), errorText(error), 'error');
            if (button) button.disabled = false;
        });
    }

    $('filter-form').addEventListener('submit', function (event) {
        event.preventDefault();
        state.page = 1;
        load();
    });

    $('borrow-rows').addEventListener('click', function (event) {
        var renew = event.target.getAttribute('data-renew');
        var giveBack = event.target.getAttribute('data-return');
        if (renew) act(renew, 'renew');
        if (giveBack) act(giveBack, 'return');
    });

    CatalogUI.initSession({ requireLogin: true, loginUrl: 'login.html', homeUrl: 'index.html', messageBox: 'page-message' })
        .then(function (user) {
            if (!user) return;
            load();
        });
})();
