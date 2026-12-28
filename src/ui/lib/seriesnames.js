/**
 * The names of the vocabulary for the mapping of time series. This is the only file that contains them.
 * The profile is a part of cimnemom: src/nmm/resources/supplied-profiles/TimeSeriesMapping
 */

const NAMESPACE = 'https://github.com/SOPTIM/cimnemom/time-series-mapping#'
/** The start of the address of each version of the profile */
export const SERIES_PROFILE = 'https://github.com/SOPTIM/cimnemom/profiles/TimeSeriesMapping/'

export const TSM = Object.fromEntries(Object.entries({
  provider: 'TimeSeriesProvider', group: 'TimeSeriesProvider.group',
  series: 'TimeSeries', providerOf: 'TimeSeries.TimeSeriesProvider',
  numberTarget: 'NumberTarget', booleanTarget: 'BooleanTarget',
  seriesOf: 'TimeSeriesTarget.TimeSeries', objectOf: 'TimeSeriesTarget.IdentifiedObject', propertyOf: 'TimeSeriesTarget.PropertyReference', profileOf: 'TimeSeriesTarget.profile',
  rule: 'NumberTarget.rule', share: 'NumberTarget.share', unit: 'NumberTarget.unit', factor: 'NumberTarget.factor', parts: 'NumberTarget.parts',
  conversion: 'BooleanTarget.conversion',
}).map(([key, name]) => [key, NAMESPACE + name]))
