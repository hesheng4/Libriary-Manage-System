(function () {
    'use strict';

    var $ = function (id) { return document.getElementById(id); };

    function errorText(error) {
        if (error && error.body && error.body.message) return error.body.message;
        return (error && error.message) || '请求失败，请稍后重试';
    }

    function info(label, value) {
        return '<div><dt>' + label + '</dt><dd>' + (value == null || value === '' ? '—' : CatalogUI.escapeHtml(value)) + '</dd></div>';
    }

    function render(book) {
        var available = Number(book.availableCopies || 0);
        var total = Number(book.totalCopies || 0);
        var status = available > 0 ? '可借 ' + available + ' 册' : '暂时无可借册数';
        var statusClass = available > 0 ? 'badge badge-ok' : 'badge badge-pending';
        document.title = book.title + ' · 图书借阅管理系统';
        $('detail-card').innerHTML = ''
            + '<div class="detail-head">'
            + '  <div><p class="eyebrow">馆藏图书</p><h1>' + CatalogUI.escapeHtml(book.title) + '</h1>'
            + '  <p class="byline">' + CatalogUI.escapeHtml(book.author || '佚名') + ' · ' + CatalogUI.escapeHtml(book.publisher || '出版社未知') + '</p></div>'
            + '  <div><span class="' + statusClass + '">' + status + '</span></div>'
            + '</div>'
            + '<div class="detail-stats four">'
            + '  <div class="detail-stat"><span>馆藏总册数</span><strong>' + total + '</strong></div>'
            + '  <div class="detail-stat"><span>当前可借</span><strong>' + available + '</strong></div>'
            + '  <div class="detail-stat"><span>历史借阅次数</span><strong>' + Number(book.borrowCount || 0) + '</strong></div>'
            + '  <div class="detail-stat"><span>当前在借</span><strong>' + Number(book.currentBorrowed || 0) + '</strong></div>'
            + '</div>'
            + '<dl class="detail-grid">'
            + info('图书编号', book.bookId)
            + info('分类', book.categoryName || '未分类')
            + info('ISBN', book.isbn)
            + info('出版社', book.publisher)
            + info('出版日期', book.publishDate)
            + info('入藏日期', book.addDate)
            + '</dl>'
            + '<div class="detail-actions">'
            + '  <a class="btn btn-primary" href="books.html">返回书库</a>'
            + '  <button class="btn btn-ghost" type="button" disabled>借阅 · M3 开放</button>'
            + '  <button class="btn btn-ghost" type="button" disabled>预约 · M4 开放</button>'
            + '</div>'
            + '<p class="form-hint" style="margin-top:12px">读借阅、预约和评论将在后续模块接入；当前版本可查看实时库存与借阅统计。</p>';
    }

    function showError(message) {
        $('detail-card').innerHTML = '<div class="empty-state"><strong>无法显示图书详情</strong><span>'
            + CatalogUI.escapeHtml(message) + '</span><p><a class="btn btn-primary" href="books.html">返回书库</a></p></div>';
    }

    var bookId = CatalogUI.params().bookId;
    CatalogUI.initSession({ loginUrl: 'login.html', homeUrl: 'index.html' });

    if (!bookId || !/^\d+$/.test(bookId)) {
        showError('缺少有效的图书编号');
        return;
    }

    LibraryApi.get('/books/' + encodeURIComponent(bookId)).then(function (response) {
        var book = response && response.data;
        if (!book) throw new Error('图书不存在');
        render(book);
    }).catch(function (error) {
        showError(error.status === 404 ? '图书不存在或已被下架' : errorText(error));
    });
})();
