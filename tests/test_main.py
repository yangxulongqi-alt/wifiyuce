import ast
import unittest
from pathlib import Path

import flet as ft


class FletApiCompatibilityTests(unittest.TestCase):
    def test_main_uses_available_flet_api(self):
        source_path = Path(__file__).resolve().parents[1] / "src" / "main.py"
        tree = ast.parse(source_path.read_text(encoding="utf-8"))
        attribute_chains = set()
        for node in ast.walk(tree):
            if not isinstance(node, ast.Attribute):
                continue
            parts = []
            current = node
            while isinstance(current, ast.Attribute):
                parts.append(current.attr)
                current = current.value
            if isinstance(current, ast.Name) and current.id == "ft":
                attribute_chains.add(tuple(reversed(parts)))

        missing = []
        for chain in sorted(attribute_chains):
            target = ft
            try:
                for part in chain:
                    target = getattr(target, part)
            except AttributeError:
                missing.append("ft." + ".".join(chain))

        self.assertEqual(missing, [])


if __name__ == "__main__":
    unittest.main()
