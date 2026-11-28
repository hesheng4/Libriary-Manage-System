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

    function fineCell(record) {
        var amount = Number(record.fineAmount || 0);
        if (!amount) return '<span class="muted-cell">—</span>';
        return '<span class="fine-text" style="margin-top:0">¥' + amount.toFixed(2) + '</span>';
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
            var canReturn = record.canReturn === true;
            var ops = '<a class="btn btn-ghost" href="../book-detail.html?bookId=' + encodeURIComponent(record.bookId) + '">图书</a>';
            if (canReturn) {
                ops += '<button class="btn btn-primary" type="button" data-return="' + CatalogUI.escapeHtml(record.recordId) + '">归还</button>';
            }
            html += '<tr>'
                + '<td><span class="record-id">#' + CatalogUI.escapeHtml(record.recordId) + '</span></td>'
                + '<td class="account-cell">' + CatalogUI.escapeHtml(record.accountName || '未知读者')
                + '<span class="sub">' + CatalogUI.escapeHtml(record.accountId) + '</span></td>'
                + '<td class="title-cell"><a class="title-link" href="../book-detail.html?bookId=' + encodeURIComponent(record.bookId) + '">'
                + CatalogUI.escapeHtml(record.bookTitle || '未知图书') + '</a>'
                + '<span class="sub">图书 #' + CatalogUI.escapeHtml(record.bookId) + '</span></td>'
                + '<td class="date-cell">' + CatalogUI.escapeHtml(record.borrowDate || '—')
                + '<span class="sub">应还 ' + CatalogUI.escapeHtml(record.dueDate || '—') + '</span></td>'
                + '<td>' + statusBadge(record)
                + '<span class="borrow-meta">续借 ' + Number(record.renewCount || 0) + ' / 1 次</span></td>'
                + '<td>' + fineCell(record) + '</td>'
                + '<td class="ops">' + ops + '</td>'
                + '</tr>';
        });
        $('borrow-rows').innerHTML = html;
    }

    function load() {
        var accountId = $('account-id').value.trim();
        if (accountId && !/^\d{12}$/.test(accountId)) {
            CatalogUI.showMessage($('page-message'), '读者账号必须是 12 位数字', 'error');
            return;
        }
        var params = { page: state.page, size: state.size };
        if (accountId) params.accountId = accountId;
        if ($('status').value !== 'ALL') params.status = $('status').value;
        if ($('overdue').checked) params.overdue = 'true';
        $('borrow-rows').innerHTML = '<tr><td colspan="7" class="muted-cell">正在加载借阅记录…</td></tr>';
        LibraryApi.get('/borrows' + CatalogUI.queryString(params)).then(function (response) {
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

    function returnRecord(recordId) {
        var record = null;
        state.records.forEach(function (item) {
            if (String(item.recordId) === String(recordId)) record = item;
        });
        if (!window.confirm('确认替读者归还《' + (record ? record.bookTitle : '该图书') + '》吗？')) return;
        var button = document.querySelector('[data-return="' + recordId + '"]');
        if (button) button.disabled = true;
        LibraryApi.post('/borrows/' + encodeURIComponent(recordId) + '/return').then(function (response) {
            CatalogUI.showMessage($('page-message'), (response && response.message) || '归还成功', 'ok');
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

    $('btn-reset').addEventListener('click', function () {
        $('filter-form').reset();
        state.page = 1;
        load();
    });

    $('borrow-rows').addEventListener('click', function (event) {
        var recordId = event.target.getAttribute('data-return');
        if (recordId) returnRecord(recordId);
    });

    CatalogUI.initSession({ requireAdmin: true, loginUrl: '../login.html', homeUrl: '../index.html', messageBox: 'page-message' })
        .then(function (user) {
            if (!user) return;
            load();
        });
})();
