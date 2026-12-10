"""Tests of the row field servePoseGap (A141 P1, E360): the seconds before a row whose keyframe shows the server in a
serve pose. Usage: python -m unittest test_serve_pose_gap"""
import unittest
import numpy as np
import chain

H = np.diag([0.01, 0.01, 1.0])          # pixels to court meters (a test scale): feet y -1000 px = -10 m (near half)


def person(feet_y, wrist_y, wrist_x=500.0, score=0.9):
    """A pose row: shoulders at y 100, hips at y 200 (torso 100 px), one wrist at (wrist_x, wrist_y), feet at feet_y."""
    k = np.zeros((17, 3))
    k[:, 2] = 0.9
    k[[5, 6], :2] = [[480, 100], [520, 100]]
    k[[11, 12], :2] = [[480, 200], [520, 200]]
    k[[9, 10], :2] = [[wrist_x, wrist_y], [500, 250]]
    k[[15, 16], :2] = [[490, feet_y], [510, feet_y]]
    return np.concatenate([[0, 400, 0, 600, feet_y, score], k.ravel()])


SERVE = person(-1000, 40)               # wrist 0.6 torso above the shoulders, 1.6 torso from the hips
REST = person(-1000, 250)               # the arm down
FAR_SERVE = person(1000, 40)            # the far half


class ServePoseGap(unittest.TestCase):
    def test_seconds_with_the_serve_pose_of_the_server_end(self):
        pose = [np.array([REST]), np.array([SERVE]), np.array([REST, FAR_SERVE]), np.array([SERVE])]
        self.assertEqual(chain.serve_pose_gap(pose, H, True, 0.0, 3.0), [1, 3])
        self.assertEqual(chain.serve_pose_gap(pose, H, False, 0.0, 3.0), [2])

    def test_window_and_weak_rows(self):
        pose = [np.array([SERVE])] * 6 + [np.array([person(-1000, 40, score=0.1)])]
        self.assertEqual(chain.serve_pose_gap(pose, H, True, 1.5, 3.2), [2, 3])
        self.assertEqual(chain.serve_pose_gap(pose, H, True, 6.0, 9.0), [])     # a weak box; the end of the video
        self.assertEqual(chain.serve_pose_gap(pose, H, True, -30.0, -2.0), [])  # before the video

    def test_player_off_the_court_is_not_the_server(self):
        pose = [np.array([person(-2500, 40)])]                                  # feet 25 m from the net
        self.assertEqual(chain.serve_pose_gap(pose, H, True, 0.0, 0.0), [])


if __name__ == "__main__":
    unittest.main()
