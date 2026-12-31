# Reads and writes graphs in the binary format Jelly-RDF 1.2 (https://w3id.org/jelly). There is no library for Julia.
# The module needs only a part of the format: IRIs and literals, triples to read, and quads to write.
# A document is a sequence of frames. A frame contains tables with the parts of the IRIs, and one column for each position of a statement.
# [impl->dsn~sparlectra-data~3]
module Jelly

export QuadWriter, finish!, quad!, read_triples

const VARINT = 0
const BYTES = 2
const COLUMN_VERSION = 3

"A position in a message of Protocol Buffers"
mutable struct Reader
    const bytes::Vector{UInt8}
    position::Int
    const stop::Int
end

is_open(reader::Reader) = reader.position <= reader.stop

function varint(reader::Reader)
    result = UInt64(0)
    shift = 0
    while true
        reader.position <= reader.stop || error("The Jelly document ended too early.")
        byte = reader.bytes[reader.position]
        reader.position += 1
        result |= UInt64(byte & 0x7f) << shift
        byte < 0x80 && return Int(result)
        shift += 7
    end
end

function message(reader::Reader)
    length = varint(reader)
    start = reader.position
    reader.position += length
    reader.position - 1 <= reader.stop || error("The Jelly document ended too early.")
    return Reader(reader.bytes, start, reader.position - 1)
end

function text(reader::Reader)
    part = message(reader)
    return GC.@preserve reader unsafe_string(pointer(part.bytes, part.position), part.stop - part.position + 1)
end

"Give the number of each field to a function. The function must read the value. A value that it does not know has the result `false`."
function each_field(read, reader::Reader)
    while is_open(reader)
        key = varint(reader)
        read(key >> 3, key & 7) === false || continue
        key & 7 == VARINT ? varint(reader) : key & 7 == BYTES ? message(reader) : error("The Jelly document contains an unknown type.")
    end
end

"A list of numbers can be one packed value, or many single values."
function numbers!(list::Vector{Int}, reader::Reader, type::Int)
    type == VARINT && return push!(list, varint(reader))
    part = message(reader)
    while is_open(part)
        push!(list, varint(part))
    end
    return list
end

"The entries of a table. They stay until a different entry gets the same number."
mutable struct Table
    const values::Vector{String}
    last::Int
end

function entries!(table::Table, reader::Reader)
    next = table.last + 1
    each_field(reader) do number, _
        if number == 1
            next = varint(reader)
        elseif number == 2
            next <= length(table.values) || resize!(table.values, next)
            table.values[next] = text(reader)
            next += 1
        else
            return false
        end
    end
    table.last = next - 1
end

"One position of all statements of a frame. The second list contains the marks for literals."
function column(reader::Reader, names::Table, prefixes::Table, rows::Int, convert)
    kinds = UInt8[]
    layouts, name_ids, prefix_ids = Int[], Int[], Int[]
    literals = String[]
    each_field(reader) do number, type
        if number == 1
            part = message(reader)
            kinds = part.bytes[part.position:part.stop]
        elseif 2 <= number <= 4
            numbers!(number == 2 ? layouts : number == 3 ? name_ids : prefix_ids, reader, type)
        elseif number == 5
            push!(literals, text(reader))
        elseif number == 9 || number == 10
            error("The Jelly document contains a term that CIM does not use.")
        else
            return false
        end
    end
    iris = iris_of(name_ids, prefix_ids, names, prefixes, convert)
    values, marks = String[], Bool[]
    sizehint!(values, rows)
    sizehint!(marks, rows)
    iri = literal = 0
    function next!(times::Int)
        run = iri + literal
        is_literal = isempty(kinds) ? isempty(iris) : (kinds[run >> 2 + 1] >> (2 * (run & 3))) & 3 == 1
        value = is_literal ? literals[literal += 1] : iris[iri += 1]
        for _ in 1:times
            push!(values, value)
            push!(marks, is_literal)
        end
    end
    place = 1
    while place <= length(layouts)
        token = layouts[place]
        count = token & 15
        count == 15 && (count += layouts[place += 1])
        token & 16 == 0 || error("The Jelly document contains a statement without a term.")
        foreach(_ -> next!(1), 1:token >> 5)
        next!(count + 2)
        place += 1
    end
    foreach(_ -> next!(1), iri + literal + 1:length(iris) + length(literals))
    length(values) == rows || error("A column in the Jelly document has a wrong length.")
    return values, marks
end

function iris_of(name_ids::Vector{Int}, prefix_ids::Vector{Int}, names::Table, prefixes::Table, convert)
    # Most IRIs occur many times. Thus the function makes each text only one time.
    known = Dict{Tuple{Int,Int},String}()
    name = prefix = 0
    single = length(prefix_ids) == 1
    return map(eachindex(name_ids)) do index
        name = name_ids[index] == 0 ? name + 1 : name_ids[index]
        id = isempty(prefix_ids) ? 0 : single ? prefix_ids[1] : prefix_ids[index]
        prefix = id == 0 ? prefix : id
        get!(() -> convert(prefix == 0 ? names.values[name] : string(prefixes.values[prefix], names.values[name])), known, (prefix, name))
    end
end

"""
Give each triple of a document to a function. Its arguments are the subject, the predicate, the object, and the mark for a literal.
The function `convert` changes each IRI before that.
"""
function read_triples(give, bytes::Vector{UInt8}, convert = identity)
    names, prefixes = Table(String[], 0), Table(String[], 0)
    document = Reader(bytes, 1, length(bytes))
    while is_open(document)
        frame = message(document)
        each_field(frame) do number, _
            number == 1 ? options!(message(frame), names, prefixes) : number == 2 ? batch(give, message(frame), names, prefixes, convert) : false
        end
    end
end

"New options make the tables empty."
function options!(row::Reader, names::Table, prefixes::Table)
    version = 0
    each_field(row) do number, _
        number == 1 || return false
        options = message(row)
        each_field(options) do field, _
            field == 15 ? (version = varint(options)) : false
        end
    end
    version == COLUMN_VERSION || error("The module cannot read version $version of Jelly.")
    names.last = prefixes.last = 0
    return nothing
end

function batch(give, reader::Reader, names::Table, prefixes::Table, convert)
    rows = 0
    columns = Dict{Int,Reader}()
    each_field(reader) do number, _
        if number == 1
            rows = varint(reader)
        elseif number == 2 || number == 3
            entries!(number == 2 ? names : prefixes, message(reader))
        elseif 6 <= number <= 9
            columns[number] = message(reader)
        else
            return false
        end
    end
    rows == 0 && return nothing
    subjects, _ = column(columns[6], names, prefixes, rows, convert)
    predicates, _ = column(columns[7], names, prefixes, rows, convert)
    objects, marks = column(columns[8], names, prefixes, rows, convert)
    for row in 1:rows
        give(subjects[row], predicates[row], objects[row], marks[row])
    end
    return nothing
end

"A frame contains not more statements than this number. Each statement has 4 terms, and thus the tables are always sufficient."
const ROWS = 1000

struct Term
    value::String
    is_literal::Bool
end

"Writes quads with IRIs and simple literals"
struct QuadWriter
    out::IOBuffer
    columns::NTuple{4,Vector{Term}}
end

QuadWriter() = QuadWriter(IOBuffer(), (Term[], Term[], Term[], Term[]))

function put_varint(out::IO, value::Integer)
    while value >= 0x80
        write(out, UInt8(value & 0x7f) | 0x80)
        value >>= 7
    end
    write(out, UInt8(value))
end

function put(out::IO, number::Int, value::Int)
    put_varint(out, number << 3 | VARINT)
    put_varint(out, value)
end

function put(out::IO, number::Int, value::Union{String,Vector{UInt8}})
    put_varint(out, number << 3 | BYTES)
    put_varint(out, sizeof(value))
    write(out, value)
end

function put(out::IO, number::Int, values::Vector{Int})
    part = IOBuffer()
    foreach(value -> put_varint(part, value), values)
    put(out, number, take!(part))
end

"Add one statement. Only the object can be a literal, and it has no datatype."
function quad!(writer::QuadWriter, subject::String, predicate::String, object::String, graph::String; is_literal::Bool = false)
    push!(writer.columns[1], Term(subject, false))
    push!(writer.columns[2], Term(predicate, false))
    push!(writer.columns[3], Term(object, is_literal))
    push!(writer.columns[4], Term(graph, false))
    length(writer.columns[1]) == ROWS && end_frame!(writer)
    return nothing
end

"The complete document"
function finish!(writer::QuadWriter)
    end_frame!(writer)
    return take!(writer.out)
end

"Each frame has its own options and tables. Thus the writer does not have to replace entries."
function end_frame!(writer::QuadWriter)
    rows = length(writer.columns[1])
    rows == 0 && return
    names, prefixes = Dict{String,Int}(), Dict{String,Int}()
    columns = [column_of(terms, names, prefixes) for terms in writer.columns]
    options = IOBuffer()
    put(options, 2, 2)
    put(options, 9, 4ROWS)
    put(options, 10, 4ROWS)
    put(options, 15, COLUMN_VERSION)
    row = IOBuffer()
    put(row, 1, take!(options))
    batch = IOBuffer()
    put(batch, 1, rows)
    put(batch, 2, table_of(names))
    put(batch, 3, table_of(prefixes))
    foreach((number, bytes) -> put(batch, number, bytes), 6:9, columns)
    frame = IOBuffer()
    put(frame, 1, take!(row))
    put(frame, 2, take!(batch))
    bytes = take!(frame)
    put_varint(writer.out, length(bytes))
    write(writer.out, bytes)
    foreach(empty!, writer.columns)
end

function table_of(ids::Dict{String,Int})
    out = IOBuffer()
    foreach(value -> put(out, 2, value), sort!(collect(keys(ids)); by = value -> ids[value]))
    return take!(out)
end

function column_of(terms::Vector{Term}, names::Dict{String,Int}, prefixes::Dict{String,Int})
    layouts, name_ids, prefix_ids = Int[], Int[], Int[]
    literals = String[]
    kinds = UInt8[]
    runs = skipped = 0
    first_row = 1
    while first_row <= length(terms)
        term = terms[first_row]
        last_row = first_row
        while last_row < length(terms) && terms[last_row + 1] == term
            last_row += 1
        end
        runs & 3 == 0 && push!(kinds, 0x00)
        term.is_literal && (kinds[end] |= 0x01 << (2 * (runs & 3)))
        runs += 1
        if term.is_literal
            push!(literals, term.value)
        else
            # The text before the last separator is the same in many IRIs.
            cut = something(findlast(in(('#', '/', ':')), term.value), 0)
            push!(prefix_ids, get!(prefixes, term.value[begin:cut], length(prefixes) + 1))
            push!(name_ids, get!(names, String(SubString(term.value, nextind(term.value, cut))), length(names) + 1))
        end
        count = last_row - first_row - 1
        if count < 0
            skipped += 1
        else
            push!(layouts, skipped << 5 | min(count, 15))
            count >= 15 && push!(layouts, count - 15)
            skipped = 0
        end
        first_row = last_row + 1
    end
    out = IOBuffer()
    isempty(literals) || isempty(name_ids) || put(out, 1, kinds)
    isempty(layouts) || put(out, 2, layouts)
    isempty(name_ids) || (put(out, 3, name_ids); put(out, 4, prefix_ids))
    foreach(value -> put(out, 5, value), literals)
    return take!(out)
end

end
