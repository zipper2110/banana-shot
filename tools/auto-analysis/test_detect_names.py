"""Each top-level function of detect.py uses only names that it defines, imports or gets from the module (the A148
progress lines of stage_pose used `lab` with no import: every pose stage in the main process of an app run failed with
a NameError; found by the A152 plan check on 2026-12-10)."""
import ast, builtins, os, unittest

HERE = os.path.dirname(os.path.abspath(__file__))


def undefined(path):
    tree = ast.parse(open(path, encoding="utf-8").read())
    known = set(dir(builtins)) | {"__file__", "__name__"}
    for n in tree.body:
        if isinstance(n, (ast.FunctionDef, ast.ClassDef)):
            known.add(n.name)
        elif isinstance(n, (ast.Import, ast.ImportFrom)):
            known.update((a.asname or a.name).split(".")[0] for a in n.names)
        elif isinstance(n, (ast.Assign, ast.AnnAssign, ast.AugAssign)):
            for t in (n.targets if isinstance(n, ast.Assign) else [n.target]):
                known.update(x.id for x in ast.walk(t) if isinstance(x, ast.Name))
    known.update(name for x in ast.walk(tree) if isinstance(x, ast.Global) for name in x.names)
    out = []
    for fn in (n for n in tree.body if isinstance(n, ast.FunctionDef)):
        local = set()
        for x in ast.walk(fn):
            if isinstance(x, ast.Name) and isinstance(x.ctx, (ast.Store, ast.Del)):
                local.add(x.id)
            elif isinstance(x, (ast.Import, ast.ImportFrom)):
                local.update((a.asname or a.name).split(".")[0] for a in x.names)
            elif isinstance(x, ast.arg):
                local.add(x.arg)
            elif isinstance(x, (ast.FunctionDef, ast.ClassDef)):
                local.add(x.name)
            elif isinstance(x, ast.ExceptHandler) and x.name:
                local.add(x.name)
        out += [f"{fn.name} line {x.lineno}: {x.id}" for x in ast.walk(fn)
                if isinstance(x, ast.Name) and isinstance(x.ctx, ast.Load) and x.id not in local | known]
    return out


class NamesTest(unittest.TestCase):
    def test_detect_py_has_no_undefined_name(self):
        self.assertEqual([], undefined(os.path.join(HERE, "detect.py")))


if __name__ == "__main__":
    unittest.main()
