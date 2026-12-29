import unittest
from check import inspect


class SecretTest(unittest.TestCase):
    def test_archive_and_config(self):
        self.assertTrue(inspect('BOOT-INF/classes/application-local.yml', b''))
        self.assertTrue(inspect('BOOT-INF/classes/application.yml', b''))
        self.assertTrue(inspect('config/private.properties', b''))
        self.assertTrue(inspect('sample.log', b'sk-' + b'x' * 30))
        self.assertTrue(inspect('a.properties', b'ai.deepseek.api-key=' + b'x' * 12))
        self.assertTrue(inspect('a.yml', b'api-key: ${KEY:unsafe-default}'))
        self.assertIsNone(inspect('a.yml', b'api-key: ${DEEPSEEK_API_KEY:}'))
        self.assertIsNone(inspect('a.properties', b'fuyao.api-key=${FUYAO_API_KEY}'))


if __name__ == '__main__':
    unittest.main()
