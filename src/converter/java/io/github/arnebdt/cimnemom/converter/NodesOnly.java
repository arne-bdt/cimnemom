package io.github.arnebdt.cimnemom.converter;

import java.util.function.Consumer;

/**
 * Adds the connectivity nodes to files that already have version 3.0. The working data of a bus-branch grid contains no
 * nodes, but each export to others needs them (rule T3).
 */
// [impl->dsn~conversion-nodes~1]
class NodesOnly extends Rules {
    NodesOnly(FileIndex own, Dependencies dependencies, Options options, Recorder notes) {
        super(own, CgmesVersion.V3_0, dependencies, options, notes, false);
    }

    @Override
    void object(ModelObject object, Consumer<ModelObject> out) {
        out.accept(object);
    }

    static final class Equipment extends NodesOnly {
        private final Nodes nodes;

        Equipment(FileIndex own, Dependencies dependencies, Options options, Recorder notes) {
            super(own, dependencies, options, notes);
            nodes = new Nodes(this);
        }

        @Override
        void start() {
            if (topologyFiles.isEmpty()) {
                throw error(Rule.H15, "connectivity nodes for EQ need TP");
            }
            nodes.findUsed();
        }

        @Override
        void object(ModelObject object, Consumer<ModelObject> out) {
            nodes.terminal(object);
            out.accept(object);
        }

        @Override
        void end(Consumer<ModelObject> out) {
            for (var id : nodes.used) {
                var node = nodes.equipmentNode(id);
                if (node != null) {
                    out.accept(node.text(MRID, node.id));
                }
            }
        }
    }

    static final class Topology extends NodesOnly {
        private final Nodes nodes;

        Topology(FileIndex own, Dependencies dependencies, Options options, Recorder notes) {
            super(own, dependencies, options, notes);
            nodes = new Nodes(this);
        }

        @Override
        void start() {
            if (equipmentFiles.isEmpty()) {
                throw error(Rule.H15, "connectivity nodes for TP need EQ");
            }
            nodes.findUsed();
        }

        @Override
        void end(Consumer<ModelObject> out) {
            nodes.links(own, out);
        }
    }
}
