(function () {
  function attach(root) {
    root.querySelectorAll('input[type="password"]').forEach(function (input) {
      if (input.parentElement && input.parentElement.classList.contains('password-control')) return;
      var control = document.createElement('span');
      control.className = 'password-control';
      input.parentNode.insertBefore(control, input);
      control.appendChild(input);
      var button = document.createElement('button');
      button.type = 'button';
      button.className = 'password-toggle';
      button.textContent = '显示';
      button.setAttribute('aria-label', '显示密码');
      button.setAttribute('aria-pressed', 'false');
      control.appendChild(button);
      button.addEventListener('click', function () {
        var shown = input.type === 'password';
        input.type = shown ? 'text' : 'password';
        button.textContent = shown ? '隐藏' : '显示';
        button.setAttribute('aria-label', shown ? '隐藏密码' : '显示密码');
        button.setAttribute('aria-pressed', String(shown));
        input.focus();
      });
    });
  }

  attach(document);
  new MutationObserver(function (records) {
    records.forEach(function (record) {
      record.addedNodes.forEach(function (node) {
        if (node.nodeType === 1) attach(node);
      });
    });
  }).observe(document.body, { childList: true, subtree: true });
})();
