(function () {
    'use strict';

    var $ = function (id) { return document.getElementById(id); };
    var state = { categories: [] };

    function errorText(error) {
        if (error && error.body && error.body.message) return error.body.message;
        return (error && error.message) || '请求失败，请稍后重试';
    }

    function parentName(parentId) {
        for (var i = 0; i < state.categories.length; i++) {
            if (String(state.categories[i].categoryId) === String(parentId)) return state.categories[i].categoryName;
        }
        return '—';
    }

    function render(categories) {
        state.categories = categories || [];
        $('result-count').textContent = state.categories.length;
        if (!state.categories.length) {
            $('category-rows').innerHTML = '';
            $('empty-state').hidden = false;
            return;
        }
        $('empty-state').hidden = true;
        var html = '';
        state.categories.forEach(function (category) {
            var level = Number(category.level || 1);
            var prefix = level > 1 ? '<span class="muted-cell">└ </span>' : '';
            html += '<tr>'
                + '<td><strong>' + prefix + CatalogUI.escapeHtml(category.categoryName) + '</strong></td>'
                + '<td><span class="badge badge-level">' + (level === 1 ? '一级' : '二级') + '</span></td>'
                + '<td>' + (category.parentId ? CatalogUI.escapeHtml(parentName(category.parentId)) : '<span class="muted-cell">—</span>') + '</td>'
                + '<td class="hide-sm muted-cell">' + CatalogUI.escapeHtml(category.description || '—') + '</td>'
                + '<td class="ops"><button class="btn btn-ghost btn-danger" type="button" data-delete="' + CatalogUI.escapeHtml(category.categoryId) + '">删除</button></td>'
                + '</tr>';
        });
        $('category-rows').innerHTML = html;
    }

    function loadCategories() {
        $('category-rows').innerHTML = '<tr><td colspan="5" class="muted-cell">正在加载分类…</td></tr>';
        LibraryApi.get('/categories').then(function (response) {
            render((response && response.data) || []);
        }).catch(function (error) {
            $('category-rows').innerHTML = '';
            CatalogUI.showMessage($('page-message'), '分类加载失败：' + errorText(error), 'error');
        });
    }

    function fillParentSelect() {
        var select = $('category-parent');
        while (select.options.length > 1) select.remove(1);
        state.categories.filter(function (category) {
            return Number(category.level || 1) === 1;
        }).forEach(function (category) {
            var option = document.createElement('option');
            option.value = category.categoryId;
            option.textContent = category.categoryName;
            select.appendChild(option);
        });
    }

    function openCreate() {
        $('category-form').reset();
        fillParentSelect();
        $('modal-message').className = 'inline-alert';
        CatalogUI.openModal('category-modal');
        $('category-name').focus();
    }

    function submitForm(event) {
        event.preventDefault();
        var name = $('category-name').value.trim();
        if (!name) {
            CatalogUI.showMessage($('modal-message'), '请填写分类名称', 'error');
            return;
        }
        var payload = {
            categoryName: name,
            description: $('category-description').value.trim() || null,
            parentId: $('category-parent').value || null
        };
        var button = $('category-submit');
        button.disabled = true;
        LibraryApi.post('/categories', payload).then(function (response) {
            CatalogUI.closeModal('category-modal');
            CatalogUI.showMessage($('page-message'), (response && response.message) || '分类已新增', 'ok');
            loadCategories();
        }).catch(function (error) {
            CatalogUI.showMessage($('modal-message'), errorText(error), 'error');
        }).finally(function () {
            button.disabled = false;
        });
    }

    function deleteCategory(categoryId) {
        var target = null;
        state.categories.forEach(function (category) {
            if (String(category.categoryId) === String(categoryId)) target = category;
        });
        if (!window.confirm('确定删除分类“' + (target ? target.categoryName : '') + '”吗？\n存在子分类或关联图书时会被拒绝。')) return;
        LibraryApi.del('/categories/' + encodeURIComponent(categoryId)).then(function () {
            CatalogUI.showMessage($('page-message'), '分类已删除', 'ok');
            loadCategories();
        }).catch(function (error) {
            CatalogUI.showMessage($('page-message'), errorText(error), 'error');
        });
    }

    $('btn-add').addEventListener('click', openCreate);
    $('category-form').addEventListener('submit', submitForm);
    document.querySelectorAll('[data-close-modal]').forEach(function (button) {
        button.addEventListener('click', function () { CatalogUI.closeModal('category-modal'); });
    });
    $('category-rows').addEventListener('click', function (event) {
        var remove = event.target.getAttribute('data-delete');
        if (remove) deleteCategory(remove);
    });

    CatalogUI.initSession({ requireAdmin: true, loginUrl: '../login.html', homeUrl: '../index.html', messageBox: 'page-message' })
        .then(function (user) {
            if (!user) return;
            loadCategories();
        });
})();
