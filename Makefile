.PHONY: test test-node test-python

# 全部离线测试；没有 make 时运行 sh scripts/test.sh
test:
	@sh scripts/test.sh

test-node:
	@node local-daily-mind/test/plugin.test.mjs
	@node --test local-daily-mind/test/app_logic.test.mjs

test-python:
	@python3 -m unittest discover -s local-daily-mind/test -p 'test_*.py' -v
